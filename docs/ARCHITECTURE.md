# Architecture

One Spring Boot deployable, split into modules. Each module: Controller (HTTP only) -> Service (rules + transaction) -> Repository (plain SQL with JdbcClient).

```
                    +--------------------------- Spring Boot app ---------------------------+
 customer/restaurant|  RequestIdFilter -> RateLimitFilter -> Security (JWT) -> Controllers   |
 rider / grader --->|                                                                        |
   HTTP + SSE       |  order/     OrderService ---- lock order row ----+                    |
                    |  payment/   SignatureVerifier -> PaymentService   |                    |
                    |  location/  LocationService -------- Redis only  |                    |
                    |  dispatch/  DispatchWorker threads (no HTTP) -----+--> PostgreSQL      |
                    |             DispatchMatcher: Redis GEO + SQL      |    (Neon)          |
                    |  tracking/  TrackingHub (SSE)  <-- Redis pub/sub -+--> Redis           |
                    |  support/   SupportService -> tools -> Claude     |    (Key Value)     |
                    |  ops/       invariants, delays, decision log      |                    |
                    +------------------------------------------------------------------------+
```

## Data placement

| Data | Where | Why |
|------|-------|-----|
| users, restaurants, menus, orders, order_events | Postgres | durable, transactional |
| riders.load / capacity | Postgres | must be locked together with the order and offer |
| offers, dispatch_jobs, dispatch_decisions | Postgres | the queue must survive crashes; unique index = final judge |
| payment_events | Postgres | idempotency key for webhooks |
| rider positions (`riders:geo`) | Redis GEO set | high write rate, only the latest value matters |
| last ping time (`riders:seen`) | Redis sorted set | online = seen in the last 60 s |
| rider's active orders (`rider:{id}:orders`) | Redis set | a ping knows whom to notify without a DB query |
| rate limit counters | Redis | O(1) atomic INCR with expiry |
| tracking events | Redis pub/sub channel `tracking` | fan out to every app instance's SSE connections |

## One order, step by step

1. `POST /api/orders` (customer, `Idempotency-Key`): `OrderService.create` -> `INSERT ... ON CONFLICT (customer_id, idempotency_key) DO NOTHING`. Status PLACED.
2. `POST /api/payments/webhook`: `SignatureVerifier` checks HMAC over raw bytes and the 5-minute window -> `PaymentService` inserts the event id and marks the order paid in one transaction.
3. `POST /api/orders/{id}/status` ACCEPTED (restaurant, needs `paid`), then READY: the same transaction inserts a `dispatch_jobs` row; after commit the worker is woken.
4. `DispatchWorker` -> `DispatchService.processOneJob()`: one transaction: claim job (`FOR UPDATE SKIP LOCKED`) -> lock order -> expire an old offer -> `DispatchMatcher` (Redis nearest online riders -> SQL picks the first with a free slot, `FOR UPDATE SKIP LOCKED`) -> `load + 1` -> insert PENDING offer (30 s) -> job runs again at expiry.
5. Rider: `GET /api/riders/{id}/offers`, `POST .../accept`: lock order -> guarded `UPDATE offers ... WHERE status='PENDING' AND expires_at > clock_timestamp()` -> set `orders.rider_id`.
6. Rider pings `POST /api/riders/{id}/location` every 5 s: Redis only -> publishes `location` events for the rider's active orders.
7. Customer `GET /api/orders/{id}/track` (SSE): snapshot, then `status` / `rider_assigned` / `location` events with a fresh ETA, heartbeat every 15 s.
8. PICKED_UP, DELIVERED (assigned rider): DELIVERED closes the accepted offer and gives the slot back, once.

## Lock order (prevents deadlocks)

Every code path takes locks in the same order: **job -> order -> offer -> rider**.
- Worker: job, order, offer, rider.
- Accept: order, offer (never the job; the worker deletes the job later).
- Status change / cancel: order, offer, rider.
- Reject: order, offer, rider; the job is updated after commit in its own statement.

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
