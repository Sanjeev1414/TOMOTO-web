# Tomato Live: order dispatch and live tracking backend

Solo entry for India AI Open, Round 2, Software Engineer (Backend), Build level. Target: submit by 26 Dec 2026, 11:59 PM IST.

## How to work with me

I am a full stack developer who knows Spring MVC. I am new to designing REST APIs. I must explain every line in a recorded walkthrough, so understanding matters as much as working code.

- Before coding a feature, explain the idea in simple English, compared with MVC where that helps. Then list the files you will create and wait for my OK.
- Work only on the current branch's feature. Small files, small methods, clear names.
- After coding, run the tests and show me the real output. Never say something works without running it.
- Then walk me through the main request, step by step, naming the files it passes through.
- End each feature with 3 interview questions. Do not give the answers until I try.
- Use small commits with honest messages. Never change commit dates. Never commit secrets.
- If the brief is unclear, tell me. Do not guess silently. Write the decision in docs/DECISIONS.md.
- Keep docs/JOURNAL.md: what broke, how we found it, how we fixed it, and where AI was wrong.
- Code must care about time and space complexity, and about security.

## Stack

- Java 21, Spring Boot (current stable), Maven
- Spring Web MVC, Validation, Security with OAuth2 Resource Server (JWT, HS256)
- PostgreSQL with Flyway migrations. JdbcClient with plain SQL, not JPA, so every lock is visible.
- Redis for rider locations and pub/sub
- springdoc-openapi matching the Spring Boot major version. Docs at /docs.
- JUnit 5 (integration tests against real Postgres and Redis)
- Docker deployment: web service on Render, Postgres on Neon, Redis on Render Key Value, all Singapore.
- React ops page (Vite), built into the jar's static folder.

## Required contract (tests depend on it, keep names exact)

| Method and path | Notes |
|---|---|
| POST /api/orders | needs Idempotency-Key header |
| POST /api/orders/:id/status | |
| POST /api/riders/:id/location | |
| POST /api/riders/:id/offers/:offerId/accept | |
| GET /api/orders/:id | |
| GET /api/orders/:id/track | SSE |
| GET /docs | OpenAPI docs |
| POST /api/support/ask | AI support |

Test hooks:
- POST /api/eval/actors, enabled by EVAL_ENABLED. Body `{"riders": n, "restaurants": n, "customers": n, "near": {"lat", "lng"}, "rider_capacity": 2}`, returns `{"riders": [{"id", "token", "capacity"}], "restaurants": [{"id", "token"}], "customers": [{"id", "token"}]}`.
- GET /api/riders/:id/offers returns `{"offers": [{"offer_id", "order_id"}]}`.
- POST /api/payments/webhook, body `{"id", "type": "payment.succeeded", "data": {"order_id", "amount"}}`, header `X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>`. Secret on the deployment: `whsec_aiopen_r2_test`.
- Order JSON includes id, status, total. JSON uses snake_case; accept camelCase aliases too.

## Rules that must never break

### Errors
Every error, including 401, 403, 404 and validation errors: `{"error": {"code": "ILLEGAL_TRANSITION", "message": "...", "details": {}, "request_id": "..."}}`.
400 bad input, 401 no or bad token, 403 wrong role or not your resource, 404 not found, 409 conflicts with current state, 429 rate limited.

### Orders
- One table in OrderStateMachine lists: from, to, allowed role.
- ACCEPTED, READY: that restaurant. PICKED_UP, DELIVERED: the assigned rider only.
- Cancel: customer in PLACED; restaurant in PLACED, ACCEPTED or READY; admin any time before PICKED_UP. Nobody after PICKED_UP.
- PLACED -> ACCEPTED needs payment (409 PAYMENT_REQUIRED). The webhook marks the order paid; it does not move the status.
- Lock the order row (FOR UPDATE) before every status change.
- Idempotency: unique (customer_id, idempotency_key) plus a body hash. Same key + body = original order; different body = 409; missing key = 400.
- The server calculates total. Money uses numeric, never double.

### Payments
- Verify over the raw bytes, before parsing JSON. Compare with MessageDigest.isEqual.
- Reject a timestamp more than 5 minutes away from now: 401.
- Store the event id with a unique constraint, in the same transaction as marking the order paid. A repeated event id returns 200 and changes nothing.
- An amount that differs from the order total never marks the order paid.

### Dispatch
- Tables: riders(load, capacity), offers, dispatch_jobs. The database is the final judge, not Java locks.
- `CHECK (load BETWEEN 0 AND capacity)`; `CREATE UNIQUE INDEX one_live_offer_per_order ON offers(order_id) WHERE status IN ('PENDING','ACCEPTED')`.
- READY and the dispatch_jobs row are saved in the same transaction.
- Workers claim jobs with FOR UPDATE SKIP LOCKED. READ COMMITTED.
- Worker, one transaction: claim job -> lock order -> stop if not READY or assigned -> expire old offer and give back its slot -> pick rider -> load + 1 -> insert offer -> run the job again at expiry.
- A pending offer reserves a capacity slot.
- Accept, one transaction: lock order, then `UPDATE offers SET status='ACCEPTED' WHERE id=:offerId AND rider_id=:riderId AND status='PENDING' AND expires_at > clock_timestamp()`. 0 rows = 409 OFFER_EXPIRED; same rider accepting the same offer again = same success.
- Accept must NOT delete the job row. Lock order everywhere: job -> order -> offer -> rider.
- DELIVERED and CANCELLED give the slot back exactly once, in the same transaction. Cancelling closes a pending offer.
- No rider found: retry after 2 seconds and widen the radius.
- GET offers shows only PENDING offers that have not expired.
- Actors made by one eval call share a batch_id; their orders try riders of the same batch first.

### Locations
- A ping writes only to Redis: GEOADD riders:geo and ZADD riders:seen in one pipeline. No Postgres write per ping.
- Online = seen in the last 60 seconds, checked when matching; a cleanup task removes old riders.
- A rider can only post their own location.

### Tracking
- SSE: snapshot first, then status and location events with a new ETA, heartbeat every 15 seconds.
- Publish after the transaction commits, through Redis pub/sub.
- Only that order's customer, restaurant, rider or an admin can subscribe.
- ETA = remaining distance x 1.3 / average speed, plus prep time if not READY. It is an estimate; say so.

### AI support
- Code finds the facts, the LLM only writes the sentence. Tools: get_order, get_order_timeline, get_delay_reason.
- Response: answer, order_id, status, delay_reason. All except answer come from the database.
- LLM slow, failing, or mentioning a different status: fixed template answer.
- Users can only ask about their own orders. Tools check this, not the prompt.
- DelayClassifier is normal Java: PAYMENT_PENDING, RESTAURANT_SLOW, NO_RIDER_AVAILABLE, RIDERS_NOT_RESPONDING, RIDER_DELAYED, ON_TIME.

### Free hosting
- With no open jobs, the worker does not query the database; woken by READY or the next offer expiry. Open jobs loaded once at startup.
- Hikari: small pool, minimum-idle=0, no keepalive queries. /health never touches the database.
- Rate limits per token, high enough for 300 orders in 2 minutes.

## Environment variables
DATABASE_URL, REDIS_URL, JWT_SECRET, WEBHOOK_SECRET, EVAL_ENABLED, ADMIN_EMAIL, ADMIN_PASSWORD, LLM_API_KEY, LLM_MODEL. See .env.example; .env is gitignored.

## Local development on this machine
- Portable tools in `.tools/` (gitignored): JDK 21, PostgreSQL 16, Redis 5.
- Postgres data: `%LOCALAPPDATA%/tomato-pgdata`; databases `tomato` and `tomato_test`.
- Start: `.tools/pgsql/bin/pg_ctl -D "$LOCALAPPDATA/tomato-pgdata" -l "$LOCALAPPDATA/tomato-pg.log" start` and `.tools/redis/redis-server.exe`.
- Run the app: `scripts/run-local.sh`. Tests: `mvn test` (JAVA_HOME = `.tools/jdk/jdk-21...`).
