# Journal

What broke, how we found it, how we fixed it, and where the AI assistant was wrong.
AI assistant used: Claude (Claude Code) to write most of the code; every change was compiled and tested.

## 2026-12-21

### Environment: no Docker, Java 17 only
- **Found:** `docker` not installed, only JDK 17, no Postgres/Redis.
- **Fix:** portable JDK 21, PostgreSQL 16 and Redis 5 (Windows build) unzipped into `.tools/` (gitignored). The Postgres data folder lives in `%LOCALAPPDATA%` because OneDrive syncing can lock database files.
- **Consequence:** tests use a real local Postgres/Redis instead of Testcontainers (DECISIONS #10).

### AI was wrong: Spring Boot version string
- **Broke:** `mvn dependency:resolve` failed: `spring-boot-starter-parent:pom:4.2.1.RELEASE` not found.
- **Found:** reading the Maven error output.
- **Cause:** the AI copied `4.2.1.RELEASE` from start.spring.io's metadata list; the real Maven version is `4.2.1` (the `.RELEASE` suffix was dropped years ago).
- **Fix:** `<version>4.2.1</version>`.

### AI was wrong: `Metrics.METERS`
- **Broke:** compile error, `cannot find symbol Metrics.METERS`.
- **Fix:** Redis has its own unit: `RedisGeoCommands.DistanceUnit.METERS`.

### App did not start: `min(run_at)` on an empty queue
- **Broke:** startup failed with `TypeMismatchDataAccessException: Result value is null`.
- **Found:** application log, stack trace pointing at `DispatchJobRepository.nextRunAt`.
- **Cause:** `SELECT min(run_at)` returns one row containing NULL when the table is empty; `.single()` rejects null.
- **Fix:** `SELECT run_at ... ORDER BY run_at LIMIT 1` + `.optional()`. Bonus: it reads one entry of the index.

### AI was wrong: casting the pipeline connection
- **Broke:** `POST /api/eval/actors` returned 500: `ClassCastException: $Proxy cannot be cast to StringRedisConnection`.
- **Found:** smoke test script against the running app, then the request id from the error JSON -> matching log line.
- **Cause:** the AI assumed `StringRedisTemplate.executePipelined` hands the callback a `StringRedisConnection`; in this Spring Data Redis version it is a proxy.
- **Fix:** wrap it: `new DefaultStringRedisConnection(connection)`.
- **Second lesson from the same bug:** the Redis write ran *after commit*, so the actors were saved but the client got a 500. Fixes: eval writes Redis inside the request (a failure now rolls back cleanly), and `AfterCommit` logs failures instead of throwing, because the data is already committed.

### Design bug caught before testing: SSE could miss an event
- **Found:** code review of `TrackingHub.subscribe`: it read the order, *then* registered the connection. A status event published in between would be lost.
- **Fix:** register first, then read the order, send the snapshot under the same lock; drop status events older than the snapshot (statuses only move forward).

### Test JVM did not exit
- **Found:** Surefire: "killing self fork JVM, 30 seconds after System.exit".
- **Cause:** open SSE connections kept Tomcat's graceful shutdown waiting.
- **Fix:** `TrackingHub.closeAll()` (`@PreDestroy`) completes every stream; `timeout-per-shutdown-phase: 10s`. Also matters for redeploys on Render.

### Simulator: 298 of 300 delivered
- **Found:** first 300-order simulator run ended with 2 orders still `PICKED_UP`.
- **Investigation:** SQL on `order_events`: both had been picked up ~50 s before the simulator's hard stop; the server invariants were all zero.
- **Cause:** the simulator's time limit, not the server. Riders carrying 2 orders deliver them one after the other, so the last trips take a while.
- **Fix:** simulator waits longer (`minutes + 10 min` hard stop) and moves riders 20x real speed.

### Flaky tests on the second full run (all were test-harness bugs, the app's invariants held)
1. **Deadlock in test setup.** `TRUNCATE` in `@BeforeEach` deadlocked with a dispatch worker still finishing a job
   left over from the previous test class (TRUNCATE locks tables one by one; the worker holds row locks across them).
   Postgres detected it and killed one side. Fix: stop the workers during the reset, start them again after.
2. **Wrong assumption in a test.** The decision-log test expected 2 candidates; eval actors are scattered ±2 km, so the
   second rider was sometimes outside the first 3 km radius. Fix: dispatch tests move riders next to the restaurant first.
3. **Connection refused under a burst.** The race test fired 300 order flows + 100 rider loops at the same instant;
   Tomcat's default accept queue (100) refused some connections on Windows. Fixes: `server.tomcat.accept-count: 1000`,
   and the test now runs order flows 32 at a time (closer to "300 orders in 2 minutes").
4. **Noisy stop.** `DispatchWorker.stop()` interrupted threads in the middle of a Redis call. Now it sets a flag, wakes the
   workers, lets each finish its transaction, and interrupts only after 5 s.
- **Verified:** three full `mvn test` runs in a row, 83/83 each time.

### AI was wrong: meaningless test metric
- The first race test tracked "max orders a rider carries at once" on the client. Each simulated rider handles offers one at a time, so it could never exceed 1: it proved nothing. Removed; capacity is proven by the database checks (`/api/ops/invariants`, `load <> 0` after the run, and the `riderAtCapacityGetsNoMoreOffers` test).

## 2026-12-21 (evening): customer app

### Race caught by a test: checkout double tap
- **Found:** `CartTest.checkoutPlacesOneOrderEvenOnADoubleTap` (5 parallel "Place order" taps, same Idempotency-Key): one order was created, but 4 taps got `400 CART_EMPTY` instead of the same order.
- **Cause:** checkout looked for the key *before* taking the cart lock. All 5 saw "no order yet", queued on the lock; when the first committed it had emptied the cart, so the others failed.
- **Fix:** take the cart lock first, then look for the key. Under READ COMMITTED each statement sees the latest commits, so the waiting taps find the committed order and return it. Never two orders, and every tap gets the same answer.

### Design bugs found by screenshots (headless Edge)
- Ops-page CSS used bare element selectors (`header`, `h1`, `button`), which leaked into the customer app (red headings, broken mobile header). Fixed by scoping ops styles under `.app`.
- The profile-setup screen rendered outside the theme wrapper, so CSS variables were undefined (no card, no button colour). Fixed by adding it to the theme scope.
- Mobile header was wider than the screen (the search input's default width), which also pushed the fixed bottom tab bar out of view. Fixed with `min-width: 0` and `overflow-x: clip`.

### AI was wrong: region on a Render static site
- **Found:** Render Blueprint screen for TOMOTA-APP: "services[0] static sites cannot have a region".
- **Cause:** the AI copied `region: singapore` from the web service into the static-site blueprint; static sites are served from Render's global CDN and take no region.
- **Fix:** removed the line from `frontend/render.yaml`.

### Deployed app showed "Cannot read properties of null (reading 'dev_otp')"
- **Found:** first test of https://tomoto-app.onrender.com, "Send OTP".
- **Investigation:** the JS bundle contained no backend URL, so the app called its own static host, which answered `POST /api/...` with an empty 200; the code then read a field of `null`.
- **Cause:** `VITE_API_BASE` was empty when Render built the static site (it is baked in at build time). Also a code weakness: the client trusted any 2xx reply to be JSON.
- **Fix:** set `VITE_API_BASE` and rebuild; `api()` now raises a clear "could not reach the server" error for non-JSON replies.

### Backend crash on first Render deploy
- **Found:** Render logs: "Exited with status 1" right after Spring Boot started.
- **Cause:** no `DATABASE_URL` yet, so the app fell back to localhost Postgres, which does not exist on Render.
- **Fix:** Neon project in Singapore; the direct (non `-pooler`) connection string in `DATABASE_URL`.

## 2026-12-22 (evening): delivery-partner app

### Admin login said "invalid password" on Render
- **Found:** the user's screenshots: right values in the Render dashboard, login still refused.
- **Cause 1:** the deploy with the new values was still "In progress"; the old instance had no `ADMIN_PASSWORD`. **Cause 2:** the browser auto-filled a different email (an extra "s").
- **Hardening:** `AuthService` now trims `ADMIN_EMAIL` / `ADMIN_PASSWORD`, because values pasted into a dashboard often carry an invisible space or newline.

### AI was wrong: my own test expected 200 from the location ping
- **Broke:** `RiderOnboardingTest` failed: "expected 200 but got 202".
- **Cause:** the test, not the app: `POST /api/riders/{id}/location` answers `202 Accepted` (the ping is stored in Redis, nothing to return).
- **Fix:** the test expects 202.

### Existing test needed an update: demo bots are now marked `automated`
- `DemoJourneyTest` made its own demo rider with `is_demo = true`; the automation now drives only `automated` riders, so the test sets both.

### Flaky check: "pings do not write to Postgres"
- **Found:** one full `mvn test` run failed `LocationTest.pingsDoNotWriteToPostgres` (31 commits seen, limit 25); the same test passed 3 runs in a row alone.
- **Cause:** the test counts *all* commits in the test database (`pg_stat_database.xact_commit`) while 50 pings run; background workers from earlier test classes add read-only commits. The ping path itself has no SQL.
- **Status:** known noisy check; if it fails again, measure only this connection's activity instead of the whole database.
