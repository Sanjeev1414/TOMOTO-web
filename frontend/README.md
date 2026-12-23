# Tomato: mobile app

The customer app of **Tomato Live** (food delivery with live rider tracking) as an installable mobile web app (PWA).
On a phone it runs full screen with bottom tabs; on a laptop it shows inside a phone frame.
Backend, API, admin dashboard and the full architecture: the **TOMOTO-web** repository (https://github.com/Sanjeev1414/TOMOTO-web).

| Live | URL |
|------|-----|
| Mobile app (this repo) | https://tomoto-app.onrender.com |
| Backend it calls | https://tomoto.onrender.com (API docs at `/docs`) |

Free tier: the first request after a quiet period can take ~1 minute while Render wakes the backend.

## Test logins

| Who | How |
|-----|-----|
| **Customer** | Any 10-digit mobile number -> "Send OTP". There is no SMS provider, so the demo OTP is shown on screen. The first login asks for name and delivery address. |
| **Delivery partner** | "Deliver & earn" tab -> mobile + OTP -> vehicle form -> switch Online. Place an order from another browser to see an offer arrive. |
| **Admin** | Not in this app: https://tomoto.onrender.com/admin (credentials are given to the organisers with the submission, not stored in a public repo). |

Place an order from any restaurant: the demo restaurant and rider play their part automatically, so the order moves
from PLACED to DELIVERED on its own and you can watch the rider on the map.

## Feature status

| Feature | Status | Files |
|---------|--------|-------|
| Phone + OTP login, profile setup after the first login | ✅ done | `customer/LoginPage.jsx`, `customer/ProfileSetup.jsx`, `customer/session.js` |
| Restaurants, menus, veg filter, search | ✅ done | `customer/HomePage.jsx`, `customer/RestaurantPage.jsx` |
| Cart saved on the server, coupons, itemised bill (server-calculated) | ✅ done | `customer/useCart.js`, `customer/CartPage.jsx`, `customer/CartWidgets.jsx` |
| Payment form (card with Luhn check, UPI, wallet); card data never leaves the browser | ✅ done | `customer/PaymentForm.jsx` |
| Place order with an `Idempotency-Key` (a double tap gives one order) | ✅ done | `customer/CartPage.jsx` |
| Live tracking over SSE: status steps, rider on the map, ETA (labelled an estimate) | ✅ done | `customer/OrderPage.jsx`, `customer/TrackMap.jsx` |
| Order history, PDF bill download | ✅ done | `customer/OrdersPage.jsx`, `customer/invoice.js` |
| AI support chat (answers from real order data through tool calls) | ✅ done | `customer/HelpPage.jsx` (AI-written when the backend has `LLM_API_KEY`, template otherwise) |
| Installable PWA, phone frame on desktop | ✅ done | `public/manifest.webmanifest`, `PhoneFrame.jsx` |
| Delivery-partner app: rider tab on login, vehicle form, Online switch (location every 5 s: phone GPS in Bengaluru, demo GPS elsewhere), offers with a 30 s countdown, accept / skip, picked up / delivered, Navigate link | ✅ done | `rider/RiderApp.jsx`, `rider/RiderSetup.jsx`, `rider/RiderHome.jsx`, `rider/useLocationPings.js` |
| Push notifications, real payment provider, real SMS | ❌ not done | out of scope for the brief |

## Run locally
```bash
npm install
npm run app            # http://localhost:5174 (phone frame), proxies /api to http://localhost:8080
npm run web            # http://localhost:5173 (full web layout)
npm run build:app      # production build into dist/ (calls https://tomoto.onrender.com unless VITE_API_BASE is set)
```
The backend must be running on port 8080 for the dev servers (see TOMOTO-web).

## Deploy on Render (static site)
1. Deploy the backend from TOMOTO-web first.
2. Render: New, then Blueprint, then select this repo (`render.yaml`).
3. Optional: set `VITE_API_BASE` to another backend URL. Empty or invalid values fall back to `https://tomoto.onrender.com`.
4. Open the site on a phone and choose "Add to Home screen" to install it.

## Security notes
- The login token is kept in the browser's local storage; React escapes all text (no `dangerouslySetInnerHTML`).
- Card and UPI details are validated in the browser and never sent to the backend.
- Prices, bills and totals always come from the server; the client never sends a price.
- Every request goes to the backend over HTTPS; the backend checks the JWT and that the order belongs to you.

## AI usage log

Built with Claude (Claude Code); each screen was checked in a real browser (and with headless-browser screenshots) against the running backend.

| Date | What AI did | Where AI was wrong and how it was fixed |
|------|-------------|------------------------------------------|
| 21 Dec | Screens: login, profile, home, menu, cart, payment, tracking, orders, help; theme; phone frame | CSS from an older page leaked into new screens (scoped it); the mobile header overflowed (`min-width: 0`); the profile screen was outside the theme |
| 22 Dec | Render static-site blueprint, backend URL handling | put a `region` on a static site (Render refuses it); the build had no backend URL, so "Send OTP" failed with "reading 'dev_otp'". Fixed with a default backend URL, ignoring blank values, and a clear error when a reply is not JSON |
| 22 Dec | This README: test logins, feature status, AI log; ARCHITECTURE.md | none found |

Architecture of the app: [ARCHITECTURE.md](ARCHITECTURE.md).
