# Architecture: Tomato mobile app

A React 19 + Vite single-page app. It holds **no business data of its own**: every price, bill, status and ETA comes
from the backend (TOMOTO-web), whose architecture and full data model are in that repo's `ARCHITECTURE.md`.

## Diagram

```
   Phone browser / installed PWA (https://tomoto-app.onrender.com, Render static site + CDN)
  +-------------------------------------------------------------------------------------+
  |  main.jsx ── VITE_SHELL=phone? ── PhoneFrame (desktop) ──> CustomerApp               |
  |                                                                                     |
  |  router.js (URL path = page)     session.js (JWT in localStorage)                   |
  |    /login  LoginPage ─ OTP ─┐     api.js ── fetch(API_BASE + path, Bearer token)     |
  |    /       HomePage         │       │   non-2xx -> error {code, message}             |
  |    /r/:id  RestaurantPage   │       │   2xx but not JSON -> API_UNREACHABLE          |
  |    /cart   CartPage ─ PaymentForm (card/UPI checked in browser, never sent)          |
  |    /orders/:id OrderPage ─ EventSource (SSE) ─ TrackMap (Leaflet) ─ invoice.js (PDF) |
  |    /help   HelpPage ─ AI support                                                     |
  +----------------------------------│--------------------------│-----------------------+
                                     │ HTTPS JSON               │ SSE  /api/orders/:id/track
                                     v                          v
                         Backend  https://tomoto.onrender.com  (Spring Boot, Postgres, Redis)
```

## Data the app uses (all owned by the backend)

| Data | Endpoint | Kept in the app? |
|------|----------|------------------|
| Session (JWT, user) | `POST /api/auth/otp/request`, `/verify`; `GET /api/me` | localStorage (so a refresh keeps you logged in) |
| Profile, address | `PUT /api/me/profile`, `GET /api/areas` | no |
| Restaurants, menus | `GET /api/restaurants`, `/api/restaurants/{id}` | no |
| Order history, timeline | `GET /api/orders/mine`, `/api/orders/{id}/timeline` | no |
| Cart, coupon, bill | `GET/PUT/DELETE /api/cart...`, `GET /api/coupons` | no: the cart lives in Postgres, so it survives a refresh or a device change |
| Order | `POST /api/cart/checkout` (Idempotency-Key), `GET /api/orders/{id}` | no |
| Payment | `POST /api/payments/mock/{orderId}/pay` -> the backend's demo provider sends a signed webhook | card / UPI data never leaves the browser |
| Live status, rider location, ETA | `GET /api/orders/{id}/track` (SSE) | in memory while the page is open |
| AI answer | `POST /api/support/ask` | no |

## Order flow in the app

1. LoginPage: phone -> OTP (shown on screen in demo mode) -> JWT saved by `session.js`. First login -> ProfileSetup.
2. RestaurantPage: "Add" calls `PUT /api/cart/items`; the server prices it and returns the bill.
3. CartPage: apply a coupon, choose a payment method; "Place order" sends one `Idempotency-Key` per checkout (kept in a ref), so a double tap gives one order.
4. PaymentForm: checks the card (Luhn, expiry, CVV) or UPI id locally, then asks the backend to pay order X.
5. OrderPage: opens an `EventSource` (the token goes in `?access_token=` because EventSource cannot set headers). The first event is a snapshot; then status, rider and location events move the steps and the map.
6. After delivery, `invoice.js` builds the PDF bill from the order the server returned.

## Trade-offs

| Choice | Gain | Cost |
|--------|------|------|
| Separate static site instead of serving from the backend | installable app on its own URL, served from a CDN | CORS needed; the backend URL is baked in at build time (`VITE_API_BASE`, default the live backend) |
| JWT in localStorage | survives refresh and app restarts | a script injected into the page could read it; mitigated by React escaping all text and no `dangerouslySetInnerHTML` |
| SSE instead of WebSockets | one-way updates over plain HTTP, auto-reconnect built in | token in the query string; server to client only |
| Tiny own router instead of a library | fewer dependencies, easy to explain | no nested routes or lazy loading |
| PDF bill built in the browser (jsPDF) | no PDF work on a 512 MB server | the bill uses the server's numbers but is drawn on the client |
| Emoji instead of food photos | no image hosting, tiny bundle | less realistic look |
