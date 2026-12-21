CREATE EXTENSION IF NOT EXISTS pgcrypto;
CREATE EXTENSION IF NOT EXISTS postgis;

-- 1. USERS
CREATE TABLE users (
    id            UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    name          VARCHAR(150) NOT NULL,
    email         VARCHAR(255) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role          VARCHAR(32)  NOT NULL CHECK (role IN ('CUSTOMER', 'RESTAURANT', 'RIDER', 'ADMIN')),
    created_at    TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 2. CUSTOMERS
CREATE TABLE customers (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID        NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    phone      VARCHAR(32),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 3. RESTAURANTS
CREATE TABLE restaurants (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id    UUID             NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    name       VARCHAR(200)     NOT NULL,
    address    VARCHAR(500)     NOT NULL,
    latitude   DOUBLE PRECISION NOT NULL CHECK (latitude BETWEEN -90 AND 90),
    longitude  DOUBLE PRECISION NOT NULL CHECK (longitude BETWEEN -180 AND 180),
    location   geography(Point, 4326),
    is_active  BOOLEAN          NOT NULL DEFAULT TRUE,
    created_at TIMESTAMPTZ      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE OR REPLACE FUNCTION sync_restaurant_location() RETURNS TRIGGER AS $$
BEGIN
    NEW.location := ST_SetSRID(ST_MakePoint(NEW.longitude, NEW.latitude), 4326)::geography;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_restaurants_sync_location
    BEFORE INSERT OR UPDATE OF latitude, longitude ON restaurants
    FOR EACH ROW EXECUTE FUNCTION sync_restaurant_location();

-- 4. RIDERS
CREATE TABLE riders (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    user_id             UUID        NOT NULL UNIQUE REFERENCES users (id) ON DELETE CASCADE,
    capacity            INTEGER     NOT NULL DEFAULT 1 CHECK (capacity > 0 AND capacity <= 10),
    current_load        INTEGER     NOT NULL DEFAULT 0 CHECK (current_load >= 0 AND current_load <= capacity),
    availability_status VARCHAR(32) NOT NULL DEFAULT 'OFFLINE' CHECK (availability_status IN ('ONLINE', 'OFFLINE', 'BUSY')),
    last_location_at    TIMESTAMPTZ,
    created_at          TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 5. ORDERS
CREATE TABLE orders (
    id                  UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    customer_id         UUID             NOT NULL REFERENCES customers (id),
    restaurant_id       UUID             NOT NULL REFERENCES restaurants (id),
    rider_id            UUID             REFERENCES riders (id),
    status              VARCHAR(32)      NOT NULL CHECK (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED')),
    total               NUMERIC(12, 2)   NOT NULL CHECK (total > 0),
    delivery_latitude   DOUBLE PRECISION NOT NULL CHECK (delivery_latitude BETWEEN -90 AND 90),
    delivery_longitude  DOUBLE PRECISION NOT NULL CHECK (delivery_longitude BETWEEN -180 AND 180),
    delivery_location   geography(Point, 4326),
    delivery_address    VARCHAR(500)     NOT NULL,
    payment_completed_at TIMESTAMPTZ,
    accepted_at         TIMESTAMPTZ,
    ready_at            TIMESTAMPTZ,
    picked_up_at        TIMESTAMPTZ,
    delivered_at        TIMESTAMPTZ,
    cancelled_at        TIMESTAMPTZ,
    cancellation_reason VARCHAR(500),
    version             BIGINT           NOT NULL DEFAULT 0,
    created_at          TIMESTAMPTZ      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at          TIMESTAMPTZ      NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE OR REPLACE FUNCTION sync_order_delivery_location() RETURNS TRIGGER AS $$
BEGIN
    NEW.delivery_location := ST_SetSRID(ST_MakePoint(NEW.delivery_longitude, NEW.delivery_latitude), 4326)::geography;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_orders_sync_delivery_location
    BEFORE INSERT OR UPDATE OF delivery_latitude, delivery_longitude ON orders
    FOR EACH ROW EXECUTE FUNCTION sync_order_delivery_location();

-- 6. ORDER ITEMS
CREATE TABLE order_items (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id   UUID           NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    item_name  VARCHAR(255)   NOT NULL,
    quantity   INTEGER        NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(12, 2) NOT NULL CHECK (unit_price > 0)
);

-- 7. PAYMENTS
CREATE TABLE payments (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id          UUID           NOT NULL REFERENCES orders (id),
    amount            NUMERIC(12, 2) NOT NULL CHECK (amount > 0),
    status            VARCHAR(32)    NOT NULL CHECK (status IN ('PENDING', 'SUCCEEDED', 'FAILED', 'REFUNDED')),
    provider_event_id VARCHAR(255)   NOT NULL UNIQUE,
    created_at        TIMESTAMPTZ    NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 8. DISPATCH OFFERS
CREATE TABLE dispatch_offers (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    order_id     UUID        NOT NULL REFERENCES orders (id),
    rider_id     UUID        NOT NULL REFERENCES riders (id),
    status       VARCHAR(32) NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'REJECTED', 'EXPIRED', 'CANCELLED')),
    offered_at   TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    expires_at   TIMESTAMPTZ NOT NULL,
    responded_at TIMESTAMPTZ
);

-- 9. ORDER EVENTS (audit trail + SSE replay via monotonic seq)
CREATE TABLE order_events (
    id         UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    seq        BIGSERIAL    NOT NULL UNIQUE,
    order_id   UUID         NOT NULL REFERENCES orders (id) ON DELETE CASCADE,
    event_type VARCHAR(64)  NOT NULL,
    metadata   JSONB        NOT NULL DEFAULT '{}'::jsonb,
    created_at TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 10. WEBHOOK EVENTS
CREATE TABLE webhook_events (
    id                UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    provider_event_id VARCHAR(255) NOT NULL UNIQUE,
    event_type        VARCHAR(128) NOT NULL,
    processing_status VARCHAR(32)  NOT NULL CHECK (processing_status IN ('PROCESSING', 'PROCESSED', 'IGNORED', 'FAILED')),
    processed_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

-- 11. IDEMPOTENCY RECORDS
CREATE TABLE idempotency_records (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    idempotency_key VARCHAR(255) NOT NULL,
    customer_id     UUID         NOT NULL REFERENCES customers (id) ON DELETE CASCADE,
    request_hash    VARCHAR(64)  NOT NULL,
    response_body   JSONB        NOT NULL,
    created_at      TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE (idempotency_key, customer_id)
);

-- 12. OUTBOX EVENTS
CREATE TABLE outbox_events (
    id           UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_id UUID         NOT NULL,
    event_type   VARCHAR(64)  NOT NULL,
    payload      JSONB        NOT NULL,
    status       VARCHAR(32)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'PUBLISHED', 'FAILED')),
    retry_count  INTEGER      NOT NULL DEFAULT 0,
    available_at TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    created_at   TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    published_at TIMESTAMPTZ
);

-- 13. PROCESSED MESSAGES (idempotent AMQP consumer guard)
CREATE TABLE processed_messages (
    message_id   UUID PRIMARY KEY,
    consumer     VARCHAR(100) NOT NULL,
    processed_at TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

