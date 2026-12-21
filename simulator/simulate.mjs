#!/usr/bin/env node
// Tomato Live simulator (G2). Uses ONLY the public HTTP API, like the graders' tests.
//
//   node simulator/simulate.mjs --base http://localhost:8080 --riders 100 --orders 200 --minutes 2
//   node simulator/simulate.mjs --base https://<your-app>.onrender.com --orders 300 --minutes 2
//
// What it does:
//   1. POST /api/eval/actors: riders, restaurants, customers near one point.
//   2. Every rider pings its location every 5 s and moves (restaurant, then customer).
//   3. Orders are spread over --minutes: create (Idempotency-Key) -> signed payment webhook
//      -> restaurant ACCEPTED -> READY after a short prep.
//   4. Riders poll their offers. 10% ignore offers, 5% accept too late (expect 409 OFFER_EXPIRED),
//      the rest accept, pick up, ride and deliver.
//   5. Prints: delivered, double assignments, capacity violations, p50/p95 READY -> first offer.
// Node 18+ (global fetch, no dependencies).

import crypto from 'node:crypto';

const args = Object.fromEntries(process.argv.slice(2).reduce((acc, a, i, all) => {
  if (a.startsWith('--')) acc.push([a.slice(2), all[i + 1]?.startsWith('--') || all[i + 1] === undefined ? 'true' : all[i + 1]]);
  return acc;
}, []));
const BASE = (args.base || 'http://localhost:8080').replace(/\/$/, '');
const RIDERS = +(args.riders || 100);
const ORDERS = +(args.orders || 200);
const MINUTES = +(args.minutes || 2);
const SECRET = args.secret || 'whsec_aiopen_r2_test';
const SPEEDUP = +(args.speedup || 20);          // riders move 20x faster than real life so a run ends in minutes
const RIDER_KMH = 25 * SPEEDUP;
const IGNORE_RATE = 0.10;
const LATE_RATE = 0.05;
const NEAR = { lat: +(args.lat || 12.9716), lng: +(args.lng || 77.5946) };
const HARD_STOP_MS = (MINUTES * 60 + 600) * 1000; // give the last riders time to finish their trips

const stats = {
  requests: 0, errors: 0, http5xx: 0, rateLimited: 0,
  created: 0, paid: 0, ready: 0, accepted: 0, lateAccept409: 0, ignored: 0, delivered: 0, cancelled: 0,
};
const latency = [];                     // ms per HTTP request
const acceptedBy = new Map();           // orderId -> Set(riderId)   (client view of assignments)
const holding = new Map();              // riderId -> current number of carried orders
let maxHeldByAnyRider = 0;
const orders = new Map();               // orderId -> { customer, restaurant, readyAt }
const sleep = ms => new Promise(r => setTimeout(r, ms));
const t0 = Date.now();

async function call(method, path, { token, body, headers = {} } = {}) {
  const started = performance.now();
  stats.requests++;
  try {
    const res = await fetch(BASE + path, {
      method,
      headers: { 'content-type': 'application/json', ...(token ? { authorization: `Bearer ${token}` } : {}), ...headers },
      body: body === undefined ? undefined : (typeof body === 'string' ? body : JSON.stringify(body)),
    });
    const text = await res.text();
    latency.push(performance.now() - started);
    if (res.status >= 500) stats.http5xx++;
    if (res.status === 429) stats.rateLimited++;
    let json = null;
    try { json = text ? JSON.parse(text) : null; } catch { /* not JSON */ }
    return { status: res.status, json };
  } catch (e) {
    stats.errors++;
    return { status: 0, json: null, error: e.message };
  }
}

// ---------- geometry ----------
function distanceM(a, b) {
  const R = 6371000, toRad = d => d * Math.PI / 180;
  const dLat = toRad(b.lat - a.lat), dLng = toRad(b.lng - a.lng);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(toRad(a.lat)) * Math.cos(toRad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}
function stepTowards(from, to, meters) {
  const d = distanceM(from, to);
  if (d <= meters) return { ...to };
  const f = meters / d;
  return { lat: from.lat + (to.lat - from.lat) * f, lng: from.lng + (to.lng - from.lng) * f };
}

// ---------- payment ----------
function signedWebhook(orderId, amount) {
  const body = JSON.stringify({ id: `evt_${crypto.randomUUID()}`, type: 'payment.succeeded', data: { order_id: orderId, amount } });
  const t = Math.floor(Date.now() / 1000);
  const v1 = crypto.createHmac('sha256', SECRET).update(`${t}.${body}`).digest('hex');
  return { body, headers: { 'X-Signature': `t=${t},v1=${v1}` } };
}

// ---------- riders ----------
async function riderLoop(rider, behaviour) {
  rider.pos = { ...rider.start };
  rider.jobs = [];                       // accepted orders: { orderId, pickup, dropoff, pickedUp }
  let lastPing = 0;
  while (Date.now() - t0 < HARD_STOP_MS && !simulationDone()) {
    const now = Date.now();
    // Move along the current job.
    const job = rider.jobs[0];
    if (job) {
      const target = job.pickedUp ? job.dropoff : job.pickup;
      rider.pos = stepTowards(rider.pos, target, (RIDER_KMH * 1000 / 3600) * 1); // ~1 s of travel per loop
      if (distanceM(rider.pos, target) < 30) {
        if (!job.pickedUp) {
          const r = await call('POST', `/api/orders/${job.orderId}/status`, { token: rider.token, body: { status: 'PICKED_UP' } });
          if (r.status === 200) job.pickedUp = true; else rider.jobs.shift();
        } else {
          const r = await call('POST', `/api/orders/${job.orderId}/status`, { token: rider.token, body: { status: 'DELIVERED' } });
          if (r.status === 200) stats.delivered++;
          rider.jobs.shift();
          holding.set(rider.id, (holding.get(rider.id) || 1) - 1);
        }
      }
    }
    if (now - lastPing >= 5000) {        // one location ping every 5 s
      lastPing = now;
      await call('POST', `/api/riders/${rider.id}/location`, { token: rider.token, body: rider.pos });
    }
    // Look for offers.
    const res = await call('GET', `/api/riders/${rider.id}/offers`, { token: rider.token });
    for (const offer of res.json?.offers || []) {
      if (rider.seen.has(offer.offer_id)) continue;
      rider.seen.add(offer.offer_id);
      if (behaviour === 'ignore') { stats.ignored++; continue; }
      if (behaviour === 'late') { lateAccept(rider, offer); continue; }
      await accept(rider, offer);
    }
    await sleep(1000);
  }
}

async function accept(rider, offer) {
  const r = await call('POST', `/api/riders/${rider.id}/offers/${offer.offer_id}/accept`, { token: rider.token });
  if (r.status !== 200) return r;
  if (!r.json.already_accepted) {
    stats.accepted++;
    if (!acceptedBy.has(offer.order_id)) acceptedBy.set(offer.order_id, new Set());
    acceptedBy.get(offer.order_id).add(rider.id);
    const held = (holding.get(rider.id) || 0) + 1;
    holding.set(rider.id, held);
    maxHeldByAnyRider = Math.max(maxHeldByAnyRider, held);
    rider.jobs.push({ orderId: offer.order_id, pickup: offer.pickup, dropoff: offer.dropoff, pickedUp: false });
  }
  return r;
}

async function lateAccept(rider, offer) {
  await sleep(35_000);                   // offers last 30 s: this must be refused
  const r = await call('POST', `/api/riders/${rider.id}/offers/${offer.offer_id}/accept`, { token: rider.token });
  if (r.status === 409) stats.lateAccept409++;
  else if (r.status === 200) console.warn('!! late accept was ACCEPTED (should be 409)', offer.offer_id);
}

// ---------- orders ----------
async function orderFlow(customer, restaurant) {
  const created = await call('POST', '/api/orders', {
    token: customer.token,
    headers: { 'Idempotency-Key': crypto.randomUUID() },
    body: { restaurant_id: restaurant.id, items: [{ name: 'Masala Dosa', quantity: 1 + Math.floor(Math.random() * 2) }] },
  });
  if (created.status !== 201) return;
  stats.created++;
  const order = created.json;
  orders.set(order.id, { customer, restaurant });
  const pay = signedWebhook(order.id, order.total);
  if ((await call('POST', '/api/payments/webhook', pay)).status === 200) stats.paid++;
  await call('POST', `/api/orders/${order.id}/status`, { token: restaurant.token, body: { status: 'ACCEPTED' } });
  await sleep(500 + Math.random() * 2500); // "cooking"
  const ready = await call('POST', `/api/orders/${order.id}/status`, { token: restaurant.token, body: { status: 'READY' } });
  if (ready.status === 200) stats.ready++;
}

let ordersStarted = 0;
function simulationDone() {
  return ordersStarted >= ORDERS && stats.delivered + stats.cancelled >= stats.ready && stats.ready > 0;
}

function percentile(values, p) {
  if (!values.length) return null;
  const sorted = [...values].sort((a, b) => a - b);
  return sorted[Math.min(sorted.length - 1, Math.floor(p / 100 * sorted.length))];
}

// ---------- main ----------
console.log(`Tomato simulator -> ${BASE}: ${RIDERS} riders, ${ORDERS} orders over ${MINUTES} min`);
const actors = await call('POST', '/api/eval/actors', {
  body: { riders: RIDERS, restaurants: Math.max(5, Math.ceil(ORDERS / 30)), customers: Math.max(10, Math.ceil(ORDERS / 4)), near: NEAR, rider_capacity: 2 },
});
if (actors.status !== 201) {
  console.error('Could not create actors (is EVAL_ENABLED=true?)', actors.status, actors.json);
  process.exit(1);
}
const { riders, restaurants, customers } = actors.json;
riders.forEach((r, i) => {
  r.start = { lat: NEAR.lat + (Math.random() - 0.5) * 0.03, lng: NEAR.lng + (Math.random() - 0.5) * 0.03 };
  r.seen = new Set();
  r.behaviour = i < RIDERS * IGNORE_RATE ? 'ignore' : i < RIDERS * (IGNORE_RATE + LATE_RATE) ? 'late' : 'normal';
});
const riderLoops = riders.map(r => riderLoop(r, r.behaviour));

const gapMs = (MINUTES * 60_000) / ORDERS;
const orderFlows = [];
for (let i = 0; i < ORDERS; i++) {
  orderFlows.push(orderFlow(customers[i % customers.length], restaurants[i % restaurants.length]));
  ordersStarted++;
  await sleep(gapMs);
}
await Promise.all(orderFlows);
const progress = setInterval(() => console.log(`  t=${Math.round((Date.now() - t0) / 1000)}s ready=${stats.ready} accepted=${stats.accepted} delivered=${stats.delivered}`), 10_000);
await Promise.all(riderLoops);
clearInterval(progress);

// ---------- report ----------
const readyToOffer = [];
let anyCustomer = customers[0];
for (const [orderId, o] of orders) {
  const r = await call('GET', `/api/orders/${orderId}`, { token: o.customer.token });
  const j = r.json;
  if (j?.ready_at && j?.first_offer_at) readyToOffer.push(new Date(j.first_offer_at) - new Date(j.ready_at));
  anyCustomer = o.customer;
}
const invariants = await call('GET', '/api/ops/invariants');
const doubleAssignments = [...acceptedBy.values()].filter(s => s.size > 1).length;

console.log('\n===== RESULT =====');
console.log(`duration                 ${Math.round((Date.now() - t0) / 1000)} s`);
console.log(`orders created/paid/ready ${stats.created}/${stats.paid}/${stats.ready}`);
console.log(`orders delivered         ${stats.delivered}`);
console.log(`double assignments       ${doubleAssignments} (client view)`);
console.log(`max orders held by 1 rider ${maxHeldByAnyRider} (capacity 2)`);
console.log(`late accepts refused     ${stats.lateAccept409} (409 OFFER_EXPIRED as expected)`);
console.log(`offers ignored           ${stats.ignored}`);
console.log(`READY -> first offer     p50 ${percentile(readyToOffer, 50)} ms, p95 ${percentile(readyToOffer, 95)} ms (n=${readyToOffer.length})`);
console.log(`HTTP latency             p50 ${Math.round(percentile(latency, 50))} ms, p95 ${Math.round(percentile(latency, 95))} ms over ${stats.requests} requests`);
console.log(`HTTP 5xx / 429 / network ${stats.http5xx} / ${stats.rateLimited} / ${stats.errors}`);
console.log(`server invariants        ${JSON.stringify(invariants.json?.checks)} ok=${invariants.json?.ok}`);
process.exit(doubleAssignments === 0 && invariants.json?.ok ? 0 : 1);
