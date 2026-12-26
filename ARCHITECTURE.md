# Tomato — System Architecture

## High-Level Design
Tomato is designed as a **Modular Monolith** in Spring Boot 3 (Java 21) backed by PostgreSQL 16 + PostGIS (source of truth), Redis (live geospatial index + Pub/Sub fan-out), and RabbitMQ (durable asynchronous dispatch messaging).

A modular monolith keeps transactional boundaries clean, eliminates unnecessary network hops for critical ACID assignment transactions, and runs as a single deployable container alongside infrastructure services.

```mermaid
flowchart LR
    C[Customer / Restaurant / Rider Clients] -->|HTTPS + JWT / SSE| API[Tomato Spring Boot App]
    PGW[Payment Provider] -->|HMAC-SHA256 Webhook| API
    API -->|ACID Transactions + Outbox| PG[(PostgreSQL 16 + PostGIS)]
    API -->|GEO + Meta + Pub/Sub| RD[(Redis 7)]
    API -->|Outbox Publisher| MQ[(RabbitMQ 3)]
    MQ -->|Async Dispatch Consumer| API
    API -->|Function Calling / Fallback| AI[Gemini API]
```

## Package / Module Architecture

| Module | Responsibility |
|---|---|
| `config` | Security (`ASYNC`/`ERROR` dispatcher permit + optional `RateLimitFilter`), Redis, RabbitMQ, OpenAPI (`/docs`), CORS/Web, scheduling, clock config |
| `common` | Standard error DTO, global exception handler (`400/401/403/404/405/406/409/415/500` always JSON), JWT auth, optional Redis `RateLimitFilter`, security ownership checks, geo math (Haversine), event records |
| `auth` | Registration, login, current user endpoint, BCrypt password hashing |
| `user` | Core `users` entity & repository (`CUSTOMER`, `RESTAURANT`, `RIDER`, `ADMIN`) |
| `customer` | Customer profile entity & repository |
| `restaurant` | Restaurant profile, coordinates, active status, ownership lookup |
| `rider` | Rider entity (`capacity`, `current_load`, `availability_status`, `last_location_at`), atomic load updates |
| `order` | Order & OrderItem entities, `OrderStateMachine`, idempotent order creation, `OrderEvent` audit trail |
| `payment` | `Payment` & `WebhookEvent`, raw-body HMAC-SHA256 signature verification, replay protection |
| `location` | Redis GEO live rider location service, 60s staleness detection, scheduled offline sweep |
| `dispatch` | `OutboxEvent`, `OutboxPublisher`, RabbitMQ dispatch consumer, candidate ranking, `DispatchOffer`, offer expiry scanner, atomic acceptance transaction |
| `tracking` | Redis Pub/Sub event broker, SSE emitter registry, `Last-Event-ID` replay, `EtaService` |
| `support` | Tool-based AI support (`SupportTools`), Gemini function-calling client, deterministic fallback, delay classifier |
| `admin` | Operational metrics and admin cancellation helpers |
| `evaluation` | `POST /api/eval/actors` gated by `EVAL_ENABLED=true` |

## Database & Concurrency Strategy

### Core Tables & Indexes
- `users`: `id (UUID)`, `name`, `email (UNIQUE)`, `password_hash`, `role`, `created_at`
- `customers`: `id (UUID)`, `user_id (UNIQUE FK -> users)`
- `restaurants`: `id (UUID)`, `user_id (UNIQUE FK -> users)`, `name`, `address`, `latitude`, `longitude`, `location (geography Point, 4326)`, `is_active`
- `riders`: `id (UUID)`, `user_id (UNIQUE FK -> users)`, `capacity`, `current_load`, `availability_status`, `last_location_at`, `created_at` — `CHECK (current_load >= 0 AND current_load <= capacity)`
- `orders`: `id (UUID)`, `customer_id`, `restaurant_id`, `rider_id`, `status`, `total (NUMERIC 12,2)`, `delivery_latitude`, `delivery_longitude`, `delivery_location (geography Point, 4326)`, `delivery_address`, `version`, `created_at`, `updated_at`
- `order_items`: `id (UUID)`, `order_id`, `item_name`, `quantity`, `unit_price (NUMERIC 12,2)`
- `payments`: `id (UUID)`, `order_id`, `amount`, `status`, `provider_event_id (UNIQUE)`, `created_at` + partial unique index allowing at most one `SUCCEEDED` payment per order
- `dispatch_offers`: `id (UUID)`, `order_id`, `rider_id`, `status`, `offered_at`, `expires_at`, `responded_at`
  - Partial unique index: `uq_dispatch_offers_one_accepted_per_order` (`WHERE status = 'ACCEPTED'`)
  - Partial unique index: `uq_dispatch_offers_one_pending_per_order` (`WHERE status = 'PENDING'`)
  - Partial unique index: `uq_dispatch_offers_pending_order_rider` (`(order_id, rider_id) WHERE status = 'PENDING'`)
- `order_events`: `id (UUID)`, `seq (BIGSERIAL)`, `order_id`, `event_type`, `metadata (JSONB)`, `created_at`
- `webhook_events`: `id (UUID)`, `provider_event_id (UNIQUE)`, `event_type`, `processing_status`, `processed_at`
- `idempotency_records`: `id (UUID)`, `idempotency_key`, `customer_id`, `request_hash`, `response_body (JSONB)`, `created_at` — `UNIQUE (idempotency_key, customer_id)`
- `outbox_events`: `id (UUID)`, `aggregate_id`, `event_type`, `payload (JSONB)`, `status`, `retry_count`, `available_at`, `created_at`, `published_at`
- `processed_messages`: `message_id (PK)`, `consumer`, `processed_at`

### Deadlock-Free Atomic Offer Acceptance Protocol
When a rider calls `POST /api/riders/{id}/offers/{offerId}/accept`, locks are always acquired in strict order:
1. `SELECT ... FROM orders WHERE id = :orderId FOR UPDATE`
2. `SELECT ... FROM riders WHERE id = :riderId FOR UPDATE`
3. `SELECT ... FROM dispatch_offers WHERE id = :offerId FOR UPDATE`

Then inside the single PostgreSQL transaction:
1. Verify `order.status == READY` and `order.rider_id IS NULL`.
2. Verify `offer.order_id == orderId`, `offer.rider_id == riderId`, `offer.status == PENDING`.
3. Verify offer is unexpired using authoritative PostgreSQL time: `expires_at > clock_timestamp()`.
4. Verify rider is `ONLINE`, location is fresh (<= 60s), and `current_load < capacity`.
5. Conditional update on `riders`: `SET current_load = current_load + 1 WHERE id = :riderId AND current_load < capacity AND availability_status = 'ONLINE'`.
6. Conditional update on `orders`: `SET rider_id = :riderId, updated_at = clock_timestamp() WHERE id = :orderId AND status = 'READY' AND rider_id IS NULL`.
7. Mark offer `ACCEPTED` (`responded_at = clock_timestamp()`).
8. Expire/cancel any other `PENDING` offers for the same order.
9. Record `ORDER_ASSIGNED` in `order_events`.
10. After commit, publish `rider_assigned` and `eta_updated` events to Redis Pub/Sub for SSE listeners.

If any conditional check fails (expired offer, order already assigned, rider at capacity, rider offline), rollback and return **HTTP 409 Conflict**.

## Asynchronous Dispatch & Outbox Architecture

```mermaid
sequenceDiagram
    participant R as Restaurant
    participant API as OrderService
    participant PG as PostgreSQL
    participant OP as OutboxPublisher
    participant MQ as RabbitMQ
    participant DW as DispatchWorker
    participant RD as Redis GEO

    R->>API: POST /api/orders/{id}/status {READY}
    API->>PG: Lock order, update READY, insert OutboxEvent(ORDER_READY)
    PG-->>API: Commit
    API-->>R: 200 OK
    OP->>PG: Poll PENDING outbox (FOR UPDATE SKIP LOCKED)
    OP->>MQ: Publish DispatchMessage (persistent)
    OP->>PG: Mark outbox PUBLISHED
    MQ->>DW: Deliver DispatchMessage
    DW->>PG: Idempotency check (processed_messages) + verify order READY & unassigned
    DW->>RD: GEOSEARCH nearby riders within radius (limit 200)
    DW->>PG: Filter online/fresh/capacity/not-previously-offered, pick nearest
    DW->>PG: Atomic INSERT DispatchOffer (ON CONFLICT DO NOTHING, expires_at = now() + 30s)
    Note over DW,PG: ExpiryScanner runs every 1s using FOR UPDATE SKIP LOCKED.<br/>Expired offers become EXPIRED and enqueue next-rider OutboxEvent.
```

## RabbitMQ Topology
- Exchange: `tomato.dispatch.exchange` (direct, durable)
- Main Queue: `tomato.dispatch.queue` (durable, DLX -> `tomato.dispatch.dlx`, routing key `dispatch.dead`)
- Retry Exchange / Queue: `tomato.dispatch.retry.exchange` -> `tomato.dispatch.retry.queue` (TTL 5s, DLX -> `tomato.dispatch.exchange`, routing key `dispatch.order`)
- Dead-Letter Exchange / Queue: `tomato.dispatch.dlx` -> `tomato.dispatch.dlq` (durable)

## Real-Time Tracking Architecture (SSE + Redis Pub/Sub)
- Live rider GPS updates (`POST /api/riders/{id}/location`) write to:
  - Redis GEO key: `riders:geo`
  - Redis Hash key: `riders:loc:{riderId}` (lat, lng, heading, speed, updated_at)
  - Redis Sorted Set: `riders:seen` (score = unix epoch ms, member = riderId)
  - Active order mapping set: `riders:orders:{riderId}` (orderIds currently assigned to rider)
- On each GPS ping, if the rider has active orders, the app recalculates ETA and publishes `rider_location` + `eta_updated` events to Redis Pub/Sub channel `tomato:order:events`.
- Each app node subscribes to `tomato:order:events` and pushes events ONLY to local `SseEmitter`s subscribed to that specific `order_id` — preventing cross-order leakage and enabling horizontal scaling across multiple API instances.
- On reconnect with `Last-Event-ID`, missed `order_events` with `seq > lastEventId` are replayed from PostgreSQL.

## Security Architecture
- Stateless JWT (HS256) with configurable `JWT_SECRET` (minimum 256-bit key enforced).
- Passwords hashed with BCrypt.
- Webhook endpoint `/api/payments/webhook` validates `X-Signature: t=<unix>,v1=<hmac>` over exact raw bytes (`"<t>.<body>"`), constant-time comparison, 5-minute replay window.
- Role- and ownership-based checks on every protected route (no IDOR).
- AI Support tools run inside authenticated context and enforce customer/admin order ownership before reading any data.

