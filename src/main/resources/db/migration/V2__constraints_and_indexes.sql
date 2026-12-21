-- Critical concurrency & uniqueness invariants enforced by PostgreSQL

-- At most one ACCEPTED dispatch offer per order (prevents double assignment)
CREATE UNIQUE INDEX uq_dispatch_offers_one_accepted_per_order
    ON dispatch_offers (order_id)
    WHERE status = 'ACCEPTED';

-- At most one active PENDING dispatch offer per order at a time (prevents duplicate concurrent offers)
CREATE UNIQUE INDEX uq_dispatch_offers_one_pending_per_order
    ON dispatch_offers (order_id)
    WHERE status = 'PENDING';

-- Defense in depth: a rider cannot hold duplicate PENDING offers for the same order
CREATE UNIQUE INDEX uq_dispatch_offers_pending_order_rider
    ON dispatch_offers (order_id, rider_id)
    WHERE status = 'PENDING';

-- At most one SUCCEEDED payment per order
CREATE UNIQUE INDEX uq_payments_one_succeeded_per_order
    ON payments (order_id)
    WHERE status = 'SUCCEEDED';

-- Geospatial GIST indexes (PostGIS)
CREATE INDEX idx_restaurants_location_gist ON restaurants USING GIST (location);
CREATE INDEX idx_orders_delivery_location_gist ON orders USING GIST (delivery_location);

-- Rider availability & staleness lookup
CREATE INDEX idx_riders_availability_last_loc
    ON riders (availability_status, last_location_at)
    WHERE availability_status = 'ONLINE';

-- Order lookup indexes
CREATE INDEX idx_orders_status_updated ON orders (status, updated_at);
CREATE INDEX idx_orders_customer_created ON orders (customer_id, created_at DESC);
CREATE INDEX idx_orders_restaurant_status ON orders (restaurant_id, status);
CREATE INDEX idx_orders_rider_status ON orders (rider_id, status) WHERE rider_id IS NOT NULL;
CREATE INDEX idx_order_items_order_id ON order_items (order_id);

-- Dispatch offer expiration & rider inbox lookup
CREATE INDEX idx_dispatch_offers_pending_expires
    ON dispatch_offers (expires_at)
    WHERE status = 'PENDING';
CREATE INDEX idx_dispatch_offers_rider_pending
    ON dispatch_offers (rider_id, status, expires_at)
    WHERE status = 'PENDING';
CREATE INDEX idx_dispatch_offers_order_id ON dispatch_offers (order_id);

-- Order events lookup & SSE replay
CREATE INDEX idx_order_events_order_seq ON order_events (order_id, seq);

-- Outbox polling index
CREATE INDEX idx_outbox_events_pending_available
    ON outbox_events (available_at, created_at)
    WHERE status = 'PENDING';

-- Idempotency cleanup lookup
CREATE INDEX idx_idempotency_created_at ON idempotency_records (created_at);

