-- Tomato Live schema. Plain SQL so every constraint and index is visible.
-- Money uses numeric (exact). Coordinates use double precision (approximate is fine for maps).

CREATE TABLE users (
    id            uuid PRIMARY KEY,
    role          text        NOT NULL CHECK (role IN ('CUSTOMER', 'RESTAURANT', 'RIDER', 'ADMIN')),
    email         text        UNIQUE,
    password_hash text,
    name          text        NOT NULL,
    lat           double precision,          -- customer home or restaurant location
    lng           double precision,
    batch_id      uuid,                       -- set for actors created by one /api/eval/actors call
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE restaurants (
    id           uuid PRIMARY KEY REFERENCES users (id),
    prep_minutes int NOT NULL DEFAULT 15 CHECK (prep_minutes BETWEEN 1 AND 180)
);

CREATE TABLE menu_items (
    id            uuid PRIMARY KEY,
    restaurant_id uuid           NOT NULL REFERENCES restaurants (id),
    name          text           NOT NULL,
    price         numeric(10, 2) NOT NULL CHECK (price > 0)
);
CREATE INDEX menu_items_restaurant ON menu_items (restaurant_id);

-- load = pending offers + accepted, not yet delivered orders. The CHECK is the final judge:
-- even if Java had a bug, Postgres refuses to let a rider go over capacity.
CREATE TABLE riders (
    id       uuid PRIMARY KEY REFERENCES users (id),
    capacity int  NOT NULL CHECK (capacity BETWEEN 1 AND 10),
    load     int  NOT NULL DEFAULT 0,
    batch_id uuid,
    CONSTRAINT rider_load_within_capacity CHECK (load BETWEEN 0 AND capacity)
);

CREATE TABLE orders (
    id              uuid PRIMARY KEY,
    customer_id     uuid           NOT NULL REFERENCES users (id),
    restaurant_id   uuid           NOT NULL REFERENCES restaurants (id),
    rider_id        uuid REFERENCES riders (id),
    status          text           NOT NULL CHECK (status IN ('PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED')),
    total           numeric(12, 2) NOT NULL CHECK (total >= 0),
    paid            boolean        NOT NULL DEFAULT false,
    items           jsonb          NOT NULL,
    pickup_lat      double precision NOT NULL,
    pickup_lng      double precision NOT NULL,
    drop_lat        double precision NOT NULL,
    drop_lng        double precision NOT NULL,
    prep_minutes    int            NOT NULL,
    batch_id        uuid,
    idempotency_key text           NOT NULL,
    request_hash    text           NOT NULL,
    created_at      timestamptz    NOT NULL DEFAULT now(),
    paid_at         timestamptz,
    accepted_at     timestamptz,
    ready_at        timestamptz,
    first_offer_at  timestamptz,
    assigned_at     timestamptz,
    picked_up_at    timestamptz,
    delivered_at    timestamptz,
    cancelled_at    timestamptz,
    -- Idempotency: the unique constraint, not a "check then insert", stops duplicate orders.
    CONSTRAINT orders_customer_idempotency UNIQUE (customer_id, idempotency_key)
);
CREATE INDEX orders_customer_created ON orders (customer_id, created_at DESC);
CREATE INDEX orders_restaurant_status ON orders (restaurant_id, status);
CREATE INDEX orders_rider_active ON orders (rider_id) WHERE status IN ('READY', 'PICKED_UP');
CREATE INDEX orders_open ON orders (status) WHERE status NOT IN ('DELIVERED', 'CANCELLED');

CREATE TABLE order_events (
    id          bigserial PRIMARY KEY,
    order_id    uuid        NOT NULL REFERENCES orders (id),
    from_status text,
    to_status   text        NOT NULL,
    actor_id    uuid,
    actor_role  text        NOT NULL,
    note        text,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX order_events_order ON order_events (order_id, id);

CREATE TABLE offers (
    id           uuid PRIMARY KEY,
    order_id     uuid        NOT NULL REFERENCES orders (id),
    rider_id     uuid        NOT NULL REFERENCES riders (id),
    status       text        NOT NULL CHECK (status IN ('PENDING', 'ACCEPTED', 'EXPIRED', 'REJECTED', 'CANCELLED', 'COMPLETED')),
    distance_m   double precision,
    created_at   timestamptz NOT NULL DEFAULT clock_timestamp(),
    expires_at   timestamptz NOT NULL,
    responded_at timestamptz
);
-- One order can never have two live offers, so it can never have two riders.
CREATE UNIQUE INDEX one_live_offer_per_order ON offers (order_id) WHERE status IN ('PENDING', 'ACCEPTED');
CREATE INDEX offers_rider_pending ON offers (rider_id) WHERE status = 'PENDING';
CREATE INDEX offers_order_rider ON offers (order_id, rider_id);

-- The queue. Saved in the same transaction as READY, so a crash cannot lose a job.
CREATE TABLE dispatch_jobs (
    order_id   uuid PRIMARY KEY REFERENCES orders (id),
    run_at     timestamptz NOT NULL DEFAULT now(),
    radius_m   int         NOT NULL,
    attempts   int         NOT NULL DEFAULT 0,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX dispatch_jobs_run_at ON dispatch_jobs (run_at);

-- "Why this rider?" log for ops.
CREATE TABLE dispatch_decisions (
    id              bigserial PRIMARY KEY,
    order_id        uuid        NOT NULL REFERENCES orders (id),
    offer_id        uuid,
    chosen_rider_id uuid,
    radius_m        int         NOT NULL,
    outcome         text        NOT NULL,
    candidates      jsonb       NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX dispatch_decisions_order ON dispatch_decisions (order_id, id);

-- Webhook idempotency: the provider's event id is the primary key.
CREATE TABLE payment_events (
    event_id    text PRIMARY KEY,
    order_id    uuid           NOT NULL REFERENCES orders (id),
    type        text           NOT NULL,
    amount      numeric(12, 2),
    outcome     text           NOT NULL,
    received_at timestamptz    NOT NULL DEFAULT now()
);
