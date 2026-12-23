# Tomato Live: order dispatch and live tracking backend

Backend for a food delivery city doing 50,000 orders a day: when food is READY, the nearest free rider gets an offer
within milliseconds, no order ever goes to two riders, no rider carries more than their capacity, and the customer
watches the rider move live with an ETA.

| Live | URL |
|------|-----|
| API + customer web app | https://tomoto.onrender.com |
| API docs (OpenAPI) | https://tomoto.onrender.com/docs |
| Admin dashboard | https://tomoto.onrender.com/admin |
| Mobile app (PWA) | https://tomoto-app.onrender.com |
| Health | https://tomoto.onrender.com/health |

Free tier: the first request after a quiet period can take ~1 minute while Render wakes the service.

**Repositories:** this one (TOMOTO-web: backend, web app, admin) and TOMOTA-APP (the mobile app, built from `frontend/`).

Java 21 · Spring Boot 4.2 · PostgreSQL (Neon) · Redis (Render Key Value) · JdbcClient + Flyway · SSE · Gemini or Claude (AI support, tool calls) · React (web, mobile PWA, admin)

## Test logins

| Who | How to log in |
|-----|---------------|
| **Customer** (web or app) | Any 10-digit mobile number -> "Send OTP". There is no SMS provider, so the demo OTP is shown on screen (`OTP_DEV_MODE=true`). First login asks for name and address. |
| **Delivery partner (rider)** | Login page -> "Deliver & earn" tab -> any 10-digit mobile + on-screen OTP -> vehicle form -> switch **Online**. Then place an order in the customer app (another browser) from a restaurant near your work area: the offer appears with a 30-second countdown. Riders who sign up in the app only get app orders, never the graders' orders. |
| **Admin** | https://tomoto.onrender.com/admin with `ADMIN_EMAIL` / `ADMIN_PASSWORD` from the deployment's environment. The password is not in this public repo; it is given to the organisers with the submission. |
| **Restaurants, riders, customers for API tests** | `POST /api/eval/actors` creates them and returns a JWT for each (enabled on the live URL): |

```bash
curl -X POST https://tomoto.onrender.com/api/eval/actors -H "Content-Type: application/json" \
  -d '{"riders": 3, "restaurants": 1, "customers": 1, "near": {"lat": 12.9716, "lng": 77.5946}, "rider_capacity": 2}'
# -> {"riders": [{"id", "token", "capacity"}], "restaurants": [{"id", "token"}], "customers": [{"id", "token"}]}
# use a token as:  -H "Authorization: Bearer <token>"
```

The 8 demo restaurants and 15 demo riders play their part automatically (`DEMO_MODE=true`), so an order placed in the
app moves through ACCEPTED, READY, PICKED_UP and DELIVERED by itself. They never touch orders created through the eval
hook, and eval riders never receive demo orders.

Payment webhook secret on the live deployment: `whsec_aiopen_r2_test`. Sign a test event with `node scripts/sign-webhook.mjs <order_id> <amount> https://tomoto.onrender.com`.

## Feature status

| Area (brief) | Status | Where |
|--------------|--------|-------|
| Order API, Idempotency-Key (same key+body = same order, different body = 409, missing = 400) | ✅ done | `order/OrderService`, unique `(customer_id, idempotency_key)` |
| JWT auth, roles customer / restaurant / rider / admin, single error format with `request_id` | ✅ done | `auth/`, `common/` |
| State machine in one table, row lock before every change, payment required before ACCEPTED | ✅ done | `order/OrderStateMachine` |
| Rider location pings (Redis GEO only, online = seen in 60 s, own location only) | ✅ done | `location/` |
| Async dispatch worker from a queue, SKIP LOCKED, zero double assignment, capacity respected | ✅ done | `dispatch/`, `DispatchRaceTest` |
| Offer expiry, late accept = 409 `OFFER_EXPIRED`, repeated accept = same success | ✅ done | `dispatch/OfferService` |
| SSE tracking: snapshot, status, location + ETA, heartbeat 15 s, after commit via Redis pub/sub | ✅ done | `tracking/` |
| Signed payment webhook: raw-bytes HMAC, constant-time compare, 5-minute window, idempotent event id, amount check | ✅ done | `payment/` |
| AI support with tool calls (`get_order`, `get_order_timeline`, `get_delay_reason`), guard + template fallback | ✅ done | `support/` (uses an LLM when `LLM_API_KEY` is set; template answers otherwise) |
| OpenAPI at `/docs` | ✅ done | springdoc |
| Test hooks: `/api/eval/actors`, `GET /api/riders/:id/offers`, webhook | ✅ done | `eval/`, `dispatch/` |
| Bonus: rate limiting (429 + Retry-After) | ✅ done | `common/RateLimitFilter` |
| Bonus: batching (same restaurant, close drop points) | ✅ done | `dispatch/DispatchMatcher` |
| Bonus: ops/admin dashboard, invariants endpoint, "why this rider?" log | ✅ done | `admin/`, `ops/`, `frontend/src/admin` |
| Extra: customer web + mobile app (OTP login, profile, menu, cart, coupons, card/UPI form, live map, PDF bill) | ✅ done | `frontend/`, `cart/`, `otp/`, `profile/` |
| Extra: delivery-partner app (OTP sign-up as rider, vehicle form, online switch with 5 s pings, offers with countdown, accept / skip, picked up / delivered) | ✅ done | `rider/`, `frontend/src/rider` |
| Bonus: surge-aware assignment | ❌ not done | listed under known limits |
| ETA on a road network | ❌ not done | straight line x 1.3, labelled as an estimate |
| Dispatch numbers measured on the live URL | ⏳ pending | local numbers below |

---

## Measured results (local run, Windows laptop, 2026-12-21)

`node simulator/simulate.mjs --riders 100 --orders 300 --minutes 2` against the app on localhost:

| Metric | Result |
|--------|--------|
| Orders created / paid / ready / delivered | 300 / 300 / 300 / 300 |
| Double assignments (client view and server check) | **0** |
| Capacity violations / load mismatches (server check) | **0 / 0** |
| Late accepts (after 30 s) refused with 409 OFFER_EXPIRED | 37 of 37 |
| READY -> first offer | p50 **58 ms**, p95 **90 ms** |
| HTTP latency over 29,380 requests | p50 5 ms, p95 28 ms; 0 errors, 0 rate-limited |

The automated race test (`DispatchRaceTest`: 100 riders, 300 orders, 8 workers, double-tapped accepts, 10% riders ignoring
offers) passes in ~18 s. Numbers against the live Render URL: *to be added after deployment*.

## Architecture

```
clients ──HTTP──> [RequestId -> RateLimit -> JWT security] -> controllers
                     order/    payment/   location/   dispatch/   tracking/   support/   ops/
                        │          │          │            │            │          │
                        └────┬─────┘          │      worker threads     │          │
                             ▼                ▼       (never in HTTP)   ▼          ▼
                        PostgreSQL         Redis GEO  ── SKIP LOCKED ── Redis pub/sub -> SSE   Claude (tools)
        (orders, offers, riders.load, jobs)  (positions, last seen)
```

Diagram, data model, lock order, complexity per operation and trade-offs: [ARCHITECTURE.md](ARCHITECTURE.md).

| Module | Responsibility |
|--------|----------------|
| `common/` | single error format with `request_id`, request id filter, rate limit filter, DB config |
| `auth/` | JWT (HS256), roles customer / restaurant / rider / admin, register + login |
| `eval/` | `POST /api/eval/actors` test hook (only when `EVAL_ENABLED=true`) |
| `order/` | create (idempotent), get, status changes via `OrderStateMachine` |
| `payment/` | signed webhook: `SignatureVerifier`, idempotent `PaymentService` |
| `location/` | pings into Redis GEO, offline detection |
| `dispatch/` | queue table, worker threads, matcher, offers (accept / reject), decision log |
| `tracking/` | SSE hub, Redis pub/sub, `EtaCalculator` |
| `support/` | `POST /api/support/ask`, tools, `DelayClassifier`, `AnswerGuard` |
| `ops/` | invariants, delay summary, decision log, map data |

## How double assignment is prevented

Three layers; any one of them alone would already stop it, the database has the final word:

1. **Workers never share a job.** A worker claims a job with `SELECT ... FROM dispatch_jobs ... FOR UPDATE SKIP LOCKED`:
   a job locked by one worker is invisible to the others.
2. **One lock order for everything.** Worker, accept, cancel and delivery all lock the **order row** first
   (`FOR UPDATE`), always in the order job -> order -> offer -> rider, so they run one at a time per order and can never deadlock.
3. **The database refuses bad states even if Java has a bug:**
   ```sql
   CREATE UNIQUE INDEX one_live_offer_per_order ON offers(order_id) WHERE status IN ('PENDING','ACCEPTED');
   CHECK (load BETWEEN 0 AND capacity)  -- on riders
   ```
   A pending offer already reserves a capacity slot (`load + 1` when offered), so accepting can never exceed capacity.

`NaiveDoubleAssignmentTest` shows the problem and the fix side by side: naive "check then update" assigns one
order to two riders every time; the unique index lets exactly one of two parallel offers in.

**Trade-off:** `SKIP LOCKED` on riders may skip the nearest rider for a few milliseconds while another worker holds
that row, so the order goes to the second nearest. We accept that for throughput.

## What if a rider accepts after the timeout?

```sql
UPDATE offers SET status = 'ACCEPTED'
WHERE id = :offerId AND rider_id = :riderId AND status = 'PENDING' AND expires_at > clock_timestamp();
```
The expiry is judged by the **database clock**. Late means 0 rows updated -> `409 OFFER_EXPIRED`. It does not matter
whether the worker already moved the order on: both take the same order lock, so only one of them can win.
Accepting the same offer twice returns the same success (`already_accepted: true`).

## How location writes scale

- A ping writes only to Redis: `GEOADD riders:geo` + `ZADD riders:seen <time>` in **one pipelined round trip**. Zero Postgres writes per ping.
- Each ping overwrites the previous one: memory is O(riders), not O(pings).
- 1,000 riders / 5 s = **200 writes/s**; 10,000 riders = **2,000 writes/s**; a single Redis handles ~100k simple ops/s.
- Next step: shard by city (`riders:geo:{city}`): a rider in one city is never matched in another.
- Online = pinged in the last 60 s; matching checks it every time, and a sweeper removes silent riders every 15 s.

## Order state machine

```
PLACED ──(restaurant, needs payment)──> ACCEPTED ──(restaurant)──> READY ──(assigned rider)──> PICKED_UP ──(assigned rider)──> DELIVERED
   └─ cancel: customer, restaurant, admin   └─ cancel: restaurant, admin   └─ cancel: restaurant, admin      (no cancel after pickup)
```
All rules live in one table: `order/OrderStateMachine.java`. Illegal pair -> 409, legal pair but wrong role -> 403,
not your order -> 403, unpaid accept -> 409 `PAYMENT_REQUIRED`. Every change is saved in `order_events` with time and actor.

## API

OpenAPI: **`/docs`**. All JSON is snake_case. Every error: `{"error": {"code", "message", "details", "request_id"}}`.

| Method | Path | Who |
|--------|------|-----|
| POST | `/api/auth/register`, `/api/auth/login` | anyone |
| POST | `/api/orders` (header `Idempotency-Key`) | customer |
| GET | `/api/orders/{id}`, `/api/orders/{id}/timeline` | its customer, restaurant, rider, admin |
| POST | `/api/orders/{id}/status` `{"status": "READY"}` | per state machine |
| GET | `/api/orders/{id}/track` (SSE) | its customer, restaurant, rider, admin |
| POST | `/api/riders/{id}/location` `{"lat", "lng"}` | that rider |
| GET | `/api/riders/{id}/offers` | that rider, admin |
| POST | `/api/riders/{id}/offers/{offerId}/accept` / `reject` | that rider |
| POST | `/api/payments/webhook` (header `X-Signature`) | payment provider |
| POST | `/api/support/ask` `{"order_id", "question"}` | order participants |
| POST | `/api/eval/actors` | graders (EVAL_ENABLED) |
| GET | `/api/ops/invariants` (public), `/api/ops/delays`, `/api/ops/decisions`, `/api/ops/map` (admin) | |

### Live tracking (SSE)

```bash
curl -N -H "Authorization: Bearer $CUSTOMER_TOKEN" http://localhost:8080/api/orders/$ORDER_ID/track
# browsers: new EventSource(`/api/orders/${id}/track?access_token=${token}`)
```
Events: `snapshot` (always first), `status`, `rider_assigned`, `location` (each carries `eta_seconds`, `eta_at`,
`eta_phase`, `rider_location`) and `heartbeat` every 15 s. Published only after the database transaction commits.
**ETA** = remaining distance x 1.3 road factor / 25 km/h, plus remaining prep time before READY. It is an estimate and says so (`eta_note`).

### Payment webhook

`X-Signature: t=<unix>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>`. Verified over the raw bytes before parsing, constant-time
comparison, timestamps older than 5 minutes rejected (401). The event id is stored in the same transaction as "paid";
the same event again returns 200 and changes nothing. A wrong amount never marks the order paid.
Try it: `node scripts/sign-webhook.mjs <order_id> <amount> [base_url]`.

### AI support

`POST /api/support/ask` answers "where is my order?" and "why is it late?". **Code finds the facts, the LLM only writes the sentence.**
The LLM (Gemini or Claude, chosen by `LLM_PROVIDER`) gets three tools (`get_order`, `get_order_timeline`, `get_delay_reason`); each tool checks in code that the caller
may see the order. `order_id`, `status`, `delay_reason`, `eta_seconds` in the response come from the database. If the LLM is
off, slow (> 8 s), refuses, or claims a different status (`AnswerGuard`), a fixed template answer is returned (`answer_source`).
`DelayClassifier` (plain Java) labels orders PAYMENT_PENDING / RESTAURANT_SLOW / NO_RIDER_AVAILABLE / RIDERS_NOT_RESPONDING /
RIDER_DELAYED / ON_TIME; `GET /api/ops/delays` counts them for ops.

### Batch ids for eval actors

All actors created by one `POST /api/eval/actors` call share a `batch_id`. Orders from that batch are offered to riders of
the same batch first, then to anyone else. Without this, riders left online from an earlier test run (who never answer)
would receive offers and slow every test down by 30-second timeouts.

## Bonus features

- **Rate limiting**: Redis fixed window per token (1200/min), 20/min for AI support, 30/min per IP for login; `429` + `Retry-After`.
- **Batching**: a rider already holding a not-yet-picked-up order from the same restaurant, with a drop point within 1.5 km, is preferred (same locks, same rules).
- **Invariants endpoint** `GET /api/ops/invariants` and an **admin dashboard** at `/admin`: KPIs, all orders, live map, invariant counters, delay reasons, "why this rider?" decision log.
- **Reject offer** endpoint so the next rider is tried immediately.

## Run locally

Needs Java 21, Maven, Node 18+, PostgreSQL 16 and Redis (or `docker compose up -d`).

```bash
createdb tomato && createdb tomato_test            # or docker compose up -d
cp .env.example .env                                # then fill in ADMIN_PASSWORD (and LLM_API_KEY for AI answers)
(cd frontend && npm install && npm run build)       # builds the web app + admin into static/
scripts/run-local.sh                                # http://localhost:8080  (EVAL_ENABLED, OTP_DEV_MODE, DEMO_MODE on)
mvn test                                            # integration tests incl. the race test, uses tomato_test + Redis db 1
(cd frontend && npm run web)                        # optional dev servers: web on :5173,
(cd frontend && npm run app)                        #                       mobile app on :5174
node simulator/simulate.mjs --riders 100 --orders 300 --minutes 2
```

## Deploy (Render + Neon + Render Key Value, all Singapore)

1. Neon: create a project in `AWS ap-southeast-1`; copy the connection string.
2. Render: New -> Blueprint -> this repo (`render.yaml` creates the Docker web service and Key Value).
3. Set `DATABASE_URL` (Neon), `ADMIN_PASSWORD`, `LLM_API_KEY` in the dashboard. `WEBHOOK_SECRET=whsec_aiopen_r2_test` and `EVAL_ENABLED=true` are preset.
4. Check `/health` and `/docs`; add an uptime monitor on `/health` every 10 minutes (it never touches the database).

Free-tier care: `/health` never queries Postgres; Hikari keeps no idle connections; the dispatch worker sleeps with zero
queries when there are no open jobs (it is woken by READY or by the next offer expiry).

## Decisions, trade-offs, known limits

- Decisions on everything the brief leaves open: [docs/DECISIONS.md](docs/DECISIONS.md).
- What broke and where AI was wrong: [docs/JOURNAL.md](docs/JOURNAL.md).
- Known limits: dispatch wake-up signal is per instance (several instances still work, via timers + SKIP LOCKED);
  surge-aware assignment is not implemented; ETA uses straight-line distance x 1.3, not a road network;
  tests use a local Postgres/Redis instead of Testcontainers (no Docker on the build machine).

## AI usage log

Code was written with Claude (Claude Code) from a written rule set ([CLAUDE.md](CLAUDE.md)): explain the idea first,
small files, run the tests and show the real output, record every unclear point in [docs/DECISIONS.md](docs/DECISIONS.md)
and every failure in [docs/JOURNAL.md](docs/JOURNAL.md). I reviewed each feature and can explain every line.

| Date | What AI did | How it was checked | Where AI was wrong (details in JOURNAL) |
|------|-------------|--------------------|------------------------------------------|
| 21 Dec | Project setup, schema (V1), auth, errors, orders + state machine, idempotency | `mvn test` against real Postgres + Redis | wrote Spring Boot version `4.2.1.RELEASE` (does not exist) |
| 21 Dec | Payment webhook, location pings, dispatch worker, offers | race test (100 riders, 300 orders, 8 workers), simulator | used `Metrics.METERS` (wrong class); cast a Redis pipeline proxy to `StringRedisConnection` (500 error) |
| 21 Dec | SSE tracking, ETA, AI support with tools, ops endpoints | tests + manual `curl -N` on the stream | SSE could miss an event (read before subscribe), found in review; a meaningless metric in a test |
| 21 Dec | Customer app (OTP, profile, cart, coupons, payment form, tracking map, PDF bill), admin dashboard | tests (checkout double tap) + screenshots in a headless browser | checkout checked the idempotency key before locking the cart (4 of 5 double taps got 400) |
| 22 Dec | Render + Neon deployment, mobile app as a static site, Gemini provider | smoke script against the live URL (all graded checks pass) | put a `region` on a static site (not allowed); the app build had no backend URL ("reading 'dev_otp'" error) |
| 22 Dec | This README's test logins, feature status, AI log; ARCHITECTURE.md data model | read against the migrations and code | none found |
| 22 Dec | Delivery-partner app: rider tab on login, vehicle form (V6), rider home | `RiderOnboardingTest` (4 tests) + an end-to-end run on localhost: app rider got the app order, delivered it, invariants ok | my test expected 200 from the location ping; the API answers 202 |

The product's own AI feature (`POST /api/support/ask`) uses Gemini (REST `generateContent` with function calling) or
Claude (official Anthropic Java SDK). The LLM only writes the sentence; the facts come from the three tools, which check access in code.
