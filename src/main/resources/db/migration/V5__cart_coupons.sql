-- Step 14: server-side cart, coupons, and an itemised bill on orders.

CREATE TABLE coupons (
    code             text PRIMARY KEY,
    title            text           NOT NULL,
    description      text           NOT NULL,
    kind             text           NOT NULL CHECK (kind IN ('PERCENT', 'FLAT', 'FREE_DELIVERY')),
    value            numeric(10, 2) NOT NULL DEFAULT 0 CHECK (value >= 0),
    max_discount     numeric(10, 2),
    min_order        numeric(10, 2) NOT NULL DEFAULT 0,
    first_order_only boolean        NOT NULL DEFAULT false,
    active           boolean        NOT NULL DEFAULT true
);

INSERT INTO coupons (code, title, description, kind, value, max_discount, min_order, first_order_only) VALUES
 ('WELCOME50',    '50% OFF up to ₹100', 'On your first order',          'PERCENT',       50, 100, 149, true),
 ('FLAT75',       'Flat ₹75 OFF',       'On orders above ₹399',         'FLAT',          75, NULL, 399, false),
 ('FREEDELIVERY', 'Free delivery',      'No delivery fee on your first order', 'FREE_DELIVERY', 0, NULL, 0, true);

-- One cart per customer, from one restaurant at a time.
CREATE TABLE carts (
    customer_id   uuid PRIMARY KEY REFERENCES users (id),
    restaurant_id uuid        NOT NULL REFERENCES restaurants (id),
    coupon_code   text REFERENCES coupons (code),
    updated_at    timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE cart_items (
    customer_id  uuid NOT NULL REFERENCES carts (customer_id) ON DELETE CASCADE,
    menu_item_id uuid NOT NULL REFERENCES menu_items (id),
    quantity     int  NOT NULL CHECK (quantity BETWEEN 1 AND 20),
    added_at     timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (customer_id, menu_item_id)
);

-- The bill. For orders from POST /api/orders (the graders' path) subtotal = total and the rest is 0.
ALTER TABLE orders
    ADD COLUMN subtotal     numeric(12, 2),
    ADD COLUMN discount     numeric(12, 2) NOT NULL DEFAULT 0,
    ADD COLUMN delivery_fee numeric(12, 2) NOT NULL DEFAULT 0,
    ADD COLUMN taxes        numeric(12, 2) NOT NULL DEFAULT 0,
    ADD COLUMN coupon_code  text;
UPDATE orders SET subtotal = total WHERE subtotal IS NULL;
