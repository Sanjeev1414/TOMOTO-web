# Architecture

One Spring Boot deployable, split into modules. Each module: Controller (HTTP only) -> Service (rules + transaction) -> Repository (plain SQL with JdbcClient, no JPA, so every lock is visible in the SQL).

## Diagram

```
                          +----------------------------- Spring Boot app (Render, Docker) ------------------------------+
  customer web/app  ----> |  RequestIdFilter -> RateLimitFilter -> Security (JWT HS256) -> Controllers                 |
  restaurant, rider       |                                                                                              |
  admin dashboard         |  order/     OrderService + OrderStateMachine ---- lock order row ----+                       |
  graders (eval hooks)    |  payment/   SignatureVerifier -> PaymentService (raw-bytes HMAC)     |                       |
       HTTP + SSE         |  location/  LocationService ---------------------- Redis only --------|------+               |
                          |  dispatch/  DispatchWorker threads (never in an HTTP request) -------+--> PostgreSQL (Neon) |
                          |             DispatchMatcher: Redis GEO -> SQL "first free rider"     |      |               |
                          |  tracking/  TrackingHub (SSE) <---- Redis pub/sub "tracking" <-------|------+--> Redis      |
                          |  support/   SupportService -> tools (access-checked) -> Gemini/Claude |   (Render KV)      |
                          |  cart/ otp/ profile/ catalog/ admin/ ops/ demo/                       |                    |
                          +----------------------------------------------------------------------------------------------+
  payment provider ---- POST /api/payments/webhook (X-Signature) ---^
```

Everything that changes an order commits to Postgres first; only **after commit** is the event published to Redis pub/sub,
and every app instance pushes it to its own SSE connections. A rolled-back change is therefore never shown to a customer.

## Data model

All tables are created by Flyway (`src/main/resources/db/migration/V1..V6`). Money is `numeric`, never `double`.

```
users (1) ──< orders >── (1) restaurants ──< menu_items
  │             │  │
  │             │  └──< order_events          (status history)
  │             ├──< offers >── (1) riders ── (1) users
  │             ├── dispatch_jobs (0..1)      (the queue)
  │             ├──< dispatch_decisions       ("why this rider?")
  │             └──< payment_events           (webhook idempotency)
  ├── riders (0..1) ── rider_profiles (0..1) (delivery partners who signed up in the app)
  ├── carts (0..1) ──< cart_items >── menu_items
  │        └── coupons
  └── otp_codes (by phone)
```

| Table | Key columns | Constraints that protect correctness |
|-------|-------------|--------------------------------------|
| `users` | id, role, email, phone, name, lat/lng (home or shop), batch_id, address fields, food_pref | role CHECK; email and phone UNIQUE |
| `restaurants` | id (= users.id), prep_minutes, cuisine, area, rating, is_demo | prep_minutes 1..180 |
| `menu_items` | restaurant_id, name, price, category, is_veg, available | price > 0 |
| `riders` | id (= users.id), **capacity, load**, batch_id, is_demo, automated (seeded demo bots) | **`CHECK (load BETWEEN 0 AND capacity)`** |
| `rider_profiles` | rider_id, vehicle_type, vehicle_number, licence_number, work_area | vehicle type CHECK; a motor vehicle must have number + licence |
| `orders` | customer_id, restaurant_id, rider_id, status, **total**, paid, items (jsonb), pickup/drop coords, idempotency_key, request_hash, bill columns (subtotal, discount, delivery_fee, taxes, coupon_code), one timestamp per stage | status CHECK; **`UNIQUE (customer_id, idempotency_key)`**; total >= 0 |
| `order_events` | order_id, from_status, to_status, actor_id, actor_role, note, created_at | append only: the timeline |
| `offers` | order_id, rider_id, status (PENDING / ACCEPTED / EXPIRED / REJECTED / CANCELLED / COMPLETED), expires_at | **`UNIQUE INDEX one_live_offer_per_order ON offers(order_id) WHERE status IN ('PENDING','ACCEPTED')`** |
| `dispatch_jobs` | order_id (PK), run_at, radius_m, attempts | one job per order; saved in the same transaction as READY |
| `dispatch_decisions` | order_id, chosen_rider_id, radius_m, outcome, candidates (jsonb) | log only |
| `payment_events` | **event_id (PK)**, order_id, type, amount, outcome | a repeated event id cannot be inserted twice |
| `otp_codes` | phone, code_hash (HMAC, never the code), attempts, expires_at | attempts >= 0; 5 tries, 5-minute TTL |
| `carts`, `cart_items` | one cart per customer, from one restaurant; quantity | quantity 1..20 |
| `coupons` | code, kind (PERCENT / FLAT / FREE_DELIVERY), value, min_order, first_order_only | kind CHECK |

Indexes on the hot paths: `dispatch_jobs(run_at)` (claim next job), `offers(rider_id) WHERE status='PENDING'` (rider's
offers), `orders(rider_id) WHERE status IN ('READY','PICKED_UP')`, `orders(status) WHERE` open, `order_events(order_id, id)`.

### Data in Redis (fast, replaceable)

| Data | Redis type | Why |
|------|-----------|-----|
| rider positions `riders:geo` | GEO set | high write rate, only the latest value matters |
| last ping time `riders:seen` | sorted set | online = seen in the last 60 s |
| rider's active orders `rider:{id}:orders` | set | a ping knows whom to notify without a DB query |
| rate limit counters | string + expiry | O(1) atomic INCR |
| tracking events, channel `tracking` | pub/sub | fan out to every app instance's SSE connections |

If Redis is lost, no order, offer or payment is lost: riders re-appear on their next ping (5 s), and SSE clients get a fresh snapshot when they reconnect.

## One order, step by step

1. `POST /api/orders` (customer, `Idempotency-Key`): `OrderService.create` -> `INSERT ... ON CONFLICT (customer_id, idempotency_key) DO NOTHING`. Same key + same body hash = the original order; different body = 409. Status PLACED. The server prices the items.
2. `POST /api/payments/webhook`: `SignatureVerifier` checks the HMAC over the raw bytes and the 5-minute window -> `PaymentService` inserts the event id and marks the order paid in one transaction. Wrong amount = never paid.
3. `POST /api/orders/{id}/status` ACCEPTED (restaurant, needs `paid`), then READY: the same transaction inserts a `dispatch_jobs` row; after commit the worker is woken.
4. `DispatchWorker` -> `DispatchService.processOneJob()`, one transaction: claim job (`FOR UPDATE SKIP LOCKED`) -> lock order -> stop if not READY or already assigned -> expire an old offer and give back its slot -> `DispatchMatcher` (Redis nearest online riders -> SQL picks the first with a free slot) -> `load + 1` -> insert PENDING offer (30 s) -> job runs again at expiry. No rider: retry in 2 s with a wider radius.
5. Rider: `GET /api/riders/{id}/offers`, `POST .../accept`: lock order -> guarded `UPDATE offers ... WHERE status='PENDING' AND expires_at > clock_timestamp()` -> set `orders.rider_id`. 0 rows = 409 `OFFER_EXPIRED`.
6. Rider pings `POST /api/riders/{id}/location` every 5 s: Redis only (one pipeline) -> publishes `location` events for the rider's active orders.
7. Customer `GET /api/orders/{id}/track` (SSE): snapshot, then `status` / `rider_assigned` / `location` events with a fresh ETA, heartbeat every 15 s.
8. PICKED_UP, DELIVERED (assigned rider): DELIVERED closes the accepted offer and gives the slot back, exactly once, in the same transaction. Cancel does the same for a pending offer.

## Lock order (prevents deadlocks)

Every code path takes locks in the same order: **job -> order -> offer -> rider**.
- Worker: job, order, offer, rider.
- Accept: order, offer (never the job; the worker deletes the job later).
- Status change / cancel: order, offer, rider.
- Reject: order, offer, rider; the job is updated after commit in its own statement.

Isolation level is READ COMMITTED everywhere; correctness comes from row locks and constraints, not from Java locks.

## Complexity (per operation)

| Operation | Time | Notes |
|-----------|------|-------|
| Location ping | O(log R) in Redis, 1-2 round trips, 0 SQL | R = riders in the GEO set |
| Nearest riders | O(N + log R) GEORADIUS + 1 pipelined ZSCORE batch | N = riders inside the radius, capped at 100 |
| Pick rider | one indexed SQL over <= 100 ids | `riders` PK lookups + `offers_order_rider` index |
| Claim job | O(log J) via `dispatch_jobs_run_at` index | J = open jobs |
| Create order | 2-4 indexed statements | unique index does the idempotency check |
| SSE fan-out per event | O(1) map lookup + O(S) sends | S = subscribers of that order; 0 SQL |
| Delay report | 2 queries + O(orders) in memory | capped at 5000 orders |
| Memory for locations | O(R) | not O(pings): each ping overwrites |

## Trade-offs

| Choice | Gain | Cost / what we gave up |
|--------|------|------------------------|
| Queue in a Postgres table (`dispatch_jobs`) instead of Kafka/RabbitMQ | job and READY commit together, so no job is ever lost; one less system to run on a free tier | a table queue tops out at a few thousand jobs/s; enough for 50,000 orders/day (~0.6/s average) |
| `FOR UPDATE SKIP LOCKED` for jobs and riders | workers never wait for each other | the nearest rider may be skipped for a few ms while another worker holds the row; the order goes to the second nearest |
| Database constraints as the final judge (unique index, CHECK) | even a Java bug cannot create a double assignment or overload | a violated constraint shows up as an error the code must handle |
| A pending offer reserves a capacity slot | accept can never overflow capacity | a rider who ignores offers blocks one slot for up to 30 s |
| Locations only in Redis | 0 Postgres writes per ping; 10,000 riders = 2,000 writes/s, easy for Redis | location history is not kept; a Redis restart forgets positions until the next ping |
| ETA = straight line x 1.3 / 25 km/h (+ prep time) | O(1), no paid maps API | not road-aware; the response says it is an estimate |
| Worker sleeps with zero queries when no jobs | free-tier database can idle; no polling cost | the wake-up signal is per instance; other instances rely on their timers (still safe because of SKIP LOCKED) |
| LLM only writes the sentence; facts come from tools | the answer can never invent a status; works with no key (template) | answers are less free-form |
| JdbcClient with plain SQL instead of JPA | every lock and query is visible and reviewable | more SQL to write by hand |
| Modular monolith instead of microservices | one deploy, transactions across modules | modules scale together; split by city or by module later |
