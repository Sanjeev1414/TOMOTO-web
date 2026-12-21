# Tomato: mobile app

The customer app of **Tomato Live** (food delivery with live rider tracking) as an installable mobile web app (PWA).
On a phone it runs full screen with bottom tabs; on a laptop it shows inside a phone frame.
Backend, API and admin dashboard: the **TOMOTO-web** repository.

**Features:** phone + OTP login, profile and delivery address, restaurants and menus, cart with coupons,
payment (card / UPI / wallet, demo provider), live order tracking on a map with ETA (Server-Sent Events),
order history, PDF bill, AI support chat.

## Run locally
```bash
npm install
npm run app            # http://localhost:5174 (phone frame), proxies /api to http://localhost:8080
npm run web            # http://localhost:5173 (full web layout)
```
The backend must be running on port 8080 (see TOMOTO-web).

## Deploy on Render (static site)
1. Deploy the backend from TOMOTO-web first and copy its URL.
2. Render: New, then Blueprint, then select this repo (`render.yaml`).
3. Set `VITE_API_BASE` to the backend URL, e.g. `https://tomoto.onrender.com`.
4. Open the site on a phone and choose "Add to Home screen" to install it.

## Security notes
- The login token is kept in the browser's local storage; React escapes all text (no `dangerouslySetInnerHTML`).
- Card and UPI details are validated in the browser and never sent to the backend.
- Prices, bills and totals always come from the server.
