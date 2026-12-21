#!/usr/bin/env node
// Signs and sends a mock "payment.succeeded" webhook, exactly like the graders do.
//
//   node scripts/sign-webhook.mjs <order_id> <amount> [base_url]
//   node scripts/sign-webhook.mjs 3f6c...e1 258 http://localhost:8080
//
// Signature: X-Signature: t=<unix seconds>,v1=<hex HMAC-SHA256(secret, "<t>.<raw body>")>
import crypto from 'node:crypto';

const [orderId, amount, base = 'http://localhost:8080'] = process.argv.slice(2);
if (!orderId || !amount) {
  console.error('usage: node scripts/sign-webhook.mjs <order_id> <amount> [base_url]');
  process.exit(1);
}
const secret = process.env.WEBHOOK_SECRET || 'whsec_aiopen_r2_test';
const body = JSON.stringify({ id: `evt_${crypto.randomUUID()}`, type: 'payment.succeeded', data: { order_id: orderId, amount: Number(amount) } });
const t = Math.floor(Date.now() / 1000);
const v1 = crypto.createHmac('sha256', secret).update(`${t}.${body}`).digest('hex');

console.log('POST', `${base}/api/payments/webhook`);
console.log('X-Signature:', `t=${t},v1=${v1}`);
console.log('body:', body);
const res = await fetch(`${base}/api/payments/webhook`, {
  method: 'POST',
  headers: { 'content-type': 'application/json', 'X-Signature': `t=${t},v1=${v1}` },
  body,
});
console.log(res.status, await res.text());
