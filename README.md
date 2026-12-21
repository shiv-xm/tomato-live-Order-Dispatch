# Tomato — High-Scale Real-Time Food Delivery & Intelligent Rider Dispatch Platform

Production-grade modular monolith backend built with **Java 21**, **Spring Boot 3.3**, **PostgreSQL 16 + PostGIS**, **Flyway**, **Redis (GEO + Pub/Sub)**, **RabbitMQ**, **Server-Sent Events (SSE)**, and **Gemini API** (with deterministic grounded fallback).

Designed for ~50,000 orders/day in one city with **strict correctness under concurrency**: zero double assignments, zero rider capacity overflows, zero expired offer acceptances, and fully idempotent order & payment processing.

---

## 1. System Architecture

```mermaid
flowchart LR
    Clients[Customers / Restaurants / Riders] -->|JWT / HTTPS / SSE| App[Tomato Spring Boot 3]
    PayGW[Payment Provider] -->|HMAC-SHA256 Webhook| App
    App -->|ACID Tx + Outbox + PostGIS| PG[(PostgreSQL 16 + PostGIS)]
    App -->|GEO + Seen ZSET + Pub/Sub| Redis[(Redis 7)]
    App -->|Outbox Publisher| MQ[(RabbitMQ 3.13)]
    MQ -->|Async Dispatch Worker| App
    App -->|Function Calling / Fallback| AI[Gemini API]
```

## 2. Technology Stack

- **Backend:** Java 21, Spring Boot 3.3.5, Spring Web, Spring Security, Spring Data JPA, Spring Validation, Spring AMQP, Actuator, Springdoc OpenAPI 2.6 (`/docs`)
- **Database:** PostgreSQL 16 + PostGIS 3.4, Flyway migrations
- **Caching & Realtime:** Redis 7 (Redis GEO, TTL metadata, Sorted Set staleness index, Redis Pub/Sub)
- **Messaging:** RabbitMQ 3.13 (direct exchange, retry queue with TTL, dead-letter queue)
- **Streaming:** Server-Sent Events (SSE) with `Last-Event-ID` DB replay
- **AI Support:** Gemini API function calling + deterministic backend-grounded fallback
- **Security:** Stateless JWT (HS256), BCrypt password hashing, raw-body HMAC-SHA256 webhook verification with constant-time comparison and replay window
- **Testing:** JUnit 5, Mockito, Spring Boot Test, Testcontainers (PostgreSQL/PostGIS, Redis, RabbitMQ)
- **Deployment:** Multi-stage Dockerfile, Docker Compose with health checks and persistent volumes

## 3. Folder Structure

```text
tomato-delivery-dispatch/
├── src/main/java/com/tomato/
│   ├── TomatoApplication.java
│   ├── config/          # Security, Redis, RabbitMQ, OpenAPI, Web, Properties
│   ├── common/          # Errors, GlobalExceptionHandler, JWT, GeoUtils, HashUtils
│   ├── auth/            # Register, login, /api/auth/me
│   ├── user/            # Core User entity & repository
│   ├── customer/        # Customer profile
│   ├── restaurant/      # Restaurant entity, PostGIS nearby query, public controller
│   ├── rider/           # Rider entity, atomic capacity SQL updates
│   ├── order/           # Order/Item/Event/Idempotency, OrderStateMachine, OrderService
│   ├── payment/         # Payment, WebhookEvent, HMAC-SHA256 raw-body verifier
│   ├── location/        # Redis GEO ingestion, 60s OfflineRiderDetector
│   ├── dispatch/        # Outbox, RabbitMQ consumer, expiry scanner, atomic offer accept
│   ├── tracking/        # SSE registry, Redis Pub/Sub subscriber, EtaService
│   ├── support/         # SupportTools, Gemini client, deterministic fallback
│   ├── admin/           # Operational metrics & surge multiplier
│   └── evaluation/      # POST /api/eval/actors (gated by EVAL_ENABLED=true)
├── src/main/resources/
│   ├── application.yml / application-dev.yml / application-prod.yml
│   └── db/migration/    # V1__init_schema.sql, V2__constraints_and_indexes.sql
├── src/test/java/com/tomato/
├── scripts/
│   └── simulate-delivery.py
├── Dockerfile
├── docker-compose.yml
├── .env.example
├── PROJECT_PLAN.md
├── ARCHITECTURE.md
└── IMPLEMENTATION_STATUS.md
```

## 4. Order Lifecycle State Machine

```mermaid
stateDiagram-v2
    [*] --> PLACED
    PLACED --> ACCEPTED: Payment SUCCEEDED (Restaurant owner)
    PLACED --> CANCELLED: Customer / Admin
    ACCEPTED --> READY: Restaurant owner
    ACCEPTED --> CANCELLED: Customer / Admin
    READY --> PICKED_UP: Assigned rider
    READY --> CANCELLED: Customer / Admin
    PICKED_UP --> DELIVERED: Assigned rider
    DELIVERED --> [*]
    CANCELLED --> [*]
```

## 5. Payment Processing Flow

```mermaid
sequenceDiagram
    participant P as Payment Provider
    participant API as PaymentController
    participant V as WebhookSignatureVerifier
    participant PG as PostgreSQL

    P->>API: POST /api/payments/webhook (raw bytes + X-Signature)
    API->>V: Verify timestamp (<= 300s) & HMAC-SHA256(secret, "t.rawBody")
    V-->>API: Valid (constant-time compare)
    API->>PG: Check webhook_events.provider_event_id uniqueness
    API->>PG: Lock order row (FOR UPDATE) & verify amount == order.total
    API->>PG: Insert webhook_event + payment(SUCCEEDED), set payment_completed_at
    API-->>P: 200 OK (idempotent on duplicate event ID)
```

## 6. Asynchronous Dispatch Sequence

```mermaid
sequenceDiagram
    participant R as Restaurant
    participant API as OrderService
    participant PG as PostgreSQL
    participant OP as OutboxPublisher
    participant MQ as RabbitMQ
    participant DW as DispatchService
    participant RD as Redis GEO

    R->>API: POST /api/orders/{id}/status {READY}
    API->>PG: Update READY + insert OutboxEvent (same TX)
    API-->>R: 200 OK
    OP->>PG: Poll PENDING (FOR UPDATE SKIP LOCKED)
    OP->>MQ: Publish DispatchMessage (persistent)
    OP->>PG: Mark PUBLISHED
    MQ->>DW: Deliver message
    DW->>PG: Idempotent processed_messages insert
    DW->>RD: GEOSEARCH nearby riders (radius, sorted asc)
    DW->>PG: Filter online/fresh/capacity/not-previously-offered
    DW->>PG: Insert DispatchOffer (PENDING, expires_at = now + 30s)
```

## 7. Atomic Rider Acceptance Transaction

```mermaid
flowchart TD
    A[POST /api/riders/id/offers/offerId/accept] --> B[1. Lock ORDER FOR UPDATE]
    B --> C[2. Lock RIDER FOR UPDATE]
    C --> D[3. Lock OFFER FOR UPDATE]
    D --> E{Order READY & unassigned?}
    E -->|No| X[Rollback -> HTTP 409]
    E -->|Yes| F{Offer PENDING & DB clock < expires_at?}
    F -->|No| X
    F -->|Yes| G{Rider ONLINE & fresh <= 60s?}
    G -->|No| X
    G -->|Yes| H[Atomic UPDATE riders: load = load + 1 WHERE load < capacity]
    H --> I{Row updated == 1?}
    I -->|No| X
    I -->|Yes| J[Atomic UPDATE orders: SET rider_id WHERE rider_id IS NULL]
    J --> K[Mark offer ACCEPTED, cancel competing offers, record OrderEvent]
    K --> L[Commit + After-Commit Redis Pub/Sub SSE event]
```

## 8. Prerequisites & Environment Configuration

- Docker Desktop (with Compose v2) — recommended for running the full stack + Testcontainers tests
- Java 21+ & Maven 3.9+ (for local builds/tests)
- Python 3.10+ (for `scripts/simulate-delivery.py`)

Copy `.env.example` to `.env` and fill in values:

```bash
cp .env.example .env
```

Key environment variables:
- `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD`
- `REDIS_HOST`, `REDIS_PORT`
- `RABBITMQ_HOST`, `RABBITMQ_PORT`, `RABBITMQ_USERNAME`, `RABBITMQ_PASSWORD`
- `JWT_SECRET` (minimum 32 bytes)
- `PAYMENT_WEBHOOK_SECRET` (set to `whsec_aiopen_r2_test` for the evaluation harness)
- `EVAL_ENABLED` (`true` for local/eval, `false` in production)
- `AI_API_KEY` (optional; deterministic grounded fallback runs when empty)

## 9. Quick Start with Docker Compose

```bash
cp .env.example .env
# Edit .env with passwords, JWT_SECRET, and PAYMENT_WEBHOOK_SECRET
docker compose up --build -d
```

Check health & Swagger UI:
- Health: `http://localhost:8080/actuator/health`
- Swagger UI: `http://localhost:8080/docs`
- RabbitMQ UI: `http://localhost:15672`

## 10. Key API Examples

### Authentication
```bash
curl -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"name":"Alice","email":"alice@example.com","password":"Password123!","role":"CUSTOMER"}'

curl -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"alice@example.com","password":"Password123!"}'

curl http://localhost:8080/api/auth/me -H "Authorization: Bearer <TOKEN>"
```

### Create Idempotent Order
```bash
curl -X POST http://localhost:8080/api/orders \
  -H "Authorization: Bearer <CUSTOMER_JWT>" \
  -H "Idempotency-Key: order-key-1" \
  -H "Content-Type: application/json" \
  -d '{
    "restaurant_id": "<RESTAURANT_UUID>",
    "delivery_latitude": 19.0860,
    "delivery_longitude": 72.8877,
    "delivery_address": "123 Marine Drive, Mumbai",
    "items": [{"item_name": "Biryani", "quantity": 1, "unit_price": 250.00}]
  }'
```

### Signed Payment Webhook
```bash
BODY='{"id":"evt_123","type":"payment.succeeded","data":{"order_id":"<ORDER_UUID>","amount":250.00}}'
TS=$(date +%s)
SIG=$(printf "%s.%s" "$TS" "$BODY" | openssl dgst -sha256 -hmac "$PAYMENT_WEBHOOK_SECRET" | awk '{print $2}')

curl -X POST http://localhost:8080/api/payments/webhook \
  -H "Content-Type: application/json" \
  -H "X-Signature: t=${TS},v1=${SIG}" \
  -d "$BODY"
```

### Rider Location, Offers & Accept
```bash
curl -X POST http://localhost:8080/api/riders/<RIDER_ID>/location \
  -H "Authorization: Bearer <RIDER_JWT>" \
  -H "Content-Type: application/json" \
  -d '{"latitude":19.0760,"longitude":72.8777,"heading":90,"speed":25}'

curl http://localhost:8080/api/riders/<RIDER_ID>/offers -H "Authorization: Bearer <RIDER_JWT>"

curl -X POST http://localhost:8080/api/riders/<RIDER_ID>/offers/<OFFER_ID>/accept \
  -H "Authorization: Bearer <RIDER_JWT>"
```

### Real-Time SSE Tracking
```bash
curl -N -H "Authorization: Bearer <CUSTOMER_JWT>" \
  "http://localhost:8080/api/orders/<ORDER_UUID>/track"
```

### AI Customer Support
```bash
curl -X POST http://localhost:8080/api/support/ask \
  -H "Authorization: Bearer <CUSTOMER_JWT>" \
  -H "Content-Type: application/json" \
  -d '{"question":"Why is my order late?","order_id":"<ORDER_UUID>"}'
```

### Evaluation Actors (when `EVAL_ENABLED=true`)
```bash
curl -X POST http://localhost:8080/api/eval/actors \
  -H "Content-Type: application/json" \
  -d '{"riders":100,"restaurants":5,"customers":100,"near":{"lat":19.0760,"lng":72.8777},"rider_capacity":2}'
```

## 11. Running Tests & Load Simulator

```bash
# Unit + Testcontainers integration/concurrency/stress tests (requires Docker running)
mvn clean test

# End-to-end load simulator against a running Tomato instance
python scripts/simulate-delivery.py --base-url http://localhost:8080 --orders 200 --riders 100
```

## 12. System Design & Interview Deep-Dives

1. **How do you prevent double assignment?**
   Strict canonical pessimistic locking (`orders -> riders -> dispatch_offers`), conditional atomic SQL (`UPDATE orders SET rider_id = :r WHERE id = :o AND status = 'READY' AND rider_id IS NULL`), and a PostgreSQL partial unique index (`uq_dispatch_offers_one_accepted_per_order` where `status = 'ACCEPTED'`). Even if two transactions race past app-level checks, the database rejects the second commit.

2. **What happens when a rider accepts after 30 seconds?**
   Acceptance verifies expiry using the **authoritative PostgreSQL clock** (`SELECT clock_timestamp() < :expiresAt`) inside the locked transaction, never trusting the client clock or an app node's drifting clock. If expired, acceptance fails with **HTTP 409 (`OFFER_EXPIRED`)**, and the `OfferExpiryScanner` marks the offer `EXPIRED` and enqueues re-dispatch to the next eligible rider.

3. **How do you enforce rider capacity?**
   A PostgreSQL `CHECK (current_load >= 0 AND current_load <= capacity)` constraint paired with a locked conditional SQL increment (`UPDATE riders SET current_load = current_load + 1 WHERE id = :id AND current_load < capacity AND availability_status = 'ONLINE'`). Capacity is atomically decremented on `DELIVERED` or `CANCELLED`.

4. **Why is RabbitMQ used?**
   Dispatching requires geospatial queries, candidate filtering, offer creation, and retries — none of which should block the restaurant's `POST /api/orders/{id}/status` HTTP request. Combining a **transactional outbox** with RabbitMQ guarantees the order transition and dispatch trigger succeed atomically and dispatch scales independently across workers with DLQ safety.

5. **How do you handle duplicate messages?**
   Every dispatch message carries a unique `messageId`. The consumer performs an atomic `INSERT INTO processed_messages ... ON CONFLICT DO NOTHING` before running dispatch. As defense-in-depth, `dispatch_offers` also has a partial unique index allowing at most one `PENDING` offer per order.

6. **How does Redis GEO work?**
   Redis encodes `(longitude, latitude)` into a 52-bit Geohash stored in a Sorted Set (`riders:geo`). `GEOSEARCH` performs bounding-box prefix scans over the sorted set and sorts results by exact distance in `O(N + log M)` time, giving sub-millisecond nearest-rider lookups in memory.

7. **How do location writes scale?**
   5-second GPS pings write exclusively to Redis (`GEOADD` + `HSET` + `ZADD`). PostgreSQL is updated only when a rider transitions online (gated by a 45-second Redis flag TTL) or when the scheduled `OfflineRiderDetector` batch-marks riders silent > 60s `OFFLINE`. This cuts relational write load by ~90%.

8. **How do you prevent webhook replay?**
   Every webhook request verifies `X-Signature: t=<unix>,v1=<hex>` over exact raw body bytes (`"<t>.<rawBody>"`) using constant-time HMAC-SHA256 comparison, rejects timestamps outside a 5-minute window, and records `provider_event_id` in `webhook_events` with a `UNIQUE` constraint so duplicates are safely ignored with zero double side effects.

9. **How does AI support avoid hallucinations?**
   The AI layer is strictly tool-based (`getOrderDetails`, `getOrderStatus`, `getRiderLocation`, `getOrderETA`, `getOrderEvents`, `analyzeDelay`). Every tool enforces order ownership before reading authoritative PostgreSQL/Redis data. Gemini receives temperature `0.0` with strict grounding instructions; when `AI_API_KEY` is unavailable or fails, a deterministic responder returns accurate facts directly from the same tools.

10. **What are the system's scalability bottlenecks?**
    At city scale (>500k orders/day), bottlenecks shift to: (a) hot restaurant row contention / PostgreSQL primary write throughput during peak dinner bursts, (b) single Redis GEO shard memory/CPU for millions of concurrent GPS pings, (c) SSE open socket fan-out on a single app instance, and (d) outbox polling frequency vs CDC (Debezium). Mitigations include read replicas, Redis Cluster sharded by city geohash cells, horizontal stateless app scaling behind Redis Pub/Sub, and logical CDC for outbox streaming.

## 13. Known Limitations

- Single-city modular monolith; multi-region sharding is documented above rather than deployed.
- When `AI_API_KEY` is unset (default local environment), AI support runs in deterministic grounded mode rather than calling Gemini externally.
- Testcontainers integration & concurrency tests require a running Docker daemon.

