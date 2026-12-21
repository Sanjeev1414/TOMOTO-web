import { useEffect, useState } from 'react';
import { api } from '../api.js';
import { navigate } from './router.js';
import TrackMap from './TrackMap.jsx';

const STEPS = [
  ['PLACED', 'Order placed', '🧾'],
  ['ACCEPTED', 'Preparing', '👨‍🍳'],
  ['READY', 'Ready for pickup', '🛍️'],
  ['PICKED_UP', 'On the way', '🛵'],
  ['DELIVERED', 'Delivered', '✅'],
];
const RANK = Object.fromEntries(STEPS.map(([s], i) => [s, i]));
const HEADLINE = {
  PLACED: 'Order placed', ACCEPTED: 'The restaurant is preparing your food', READY: 'Food is ready',
  PICKED_UP: 'Your order is on the way', DELIVERED: 'Delivered. Enjoy your meal!', CANCELLED: 'Order cancelled',
};

// Order details: pay (if not paid yet), then live tracking over SSE with the rider on the map.
export default function OrderPage({ id, token }) {
  const [order, setOrder] = useState(null);
  const [live, setLive] = useState(null);
  const [events, setEvents] = useState([]);
  const [method, setMethod] = useState('upi');
  const [paying, setPaying] = useState(false);
  const [error, setError] = useState('');

  const load = () => api(`/api/orders/${id}`, { token }).then(setOrder).catch(e => setError(e.message));
  const loadTimeline = () => api(`/api/orders/${id}/timeline`, { token }).then(r => setEvents(r.events)).catch(() => {});

  useEffect(() => { load(); loadTimeline(); }, [id]);

  // Live updates: snapshot first, then status / rider_assigned / location events (each with a new ETA).
  useEffect(() => {
    const es = new EventSource(`/api/orders/${id}/track?access_token=${encodeURIComponent(token)}`);
    const onEvent = ev => {
      const data = JSON.parse(ev.data);
      setLive(data);
      if (ev.type === 'status' || ev.type === 'rider_assigned') { load(); loadTimeline(); }
    };
    ['snapshot', 'status', 'location', 'rider_assigned'].forEach(t => es.addEventListener(t, onEvent));
    es.onerror = () => es.readyState === EventSource.CLOSED && es.close();
    return () => es.close();
  }, [id, token]);

  async function pay() {
    setPaying(true);
    setError('');
    try {
      await api(`/api/payments/mock/${id}/pay`, { token, method: 'POST' });
      await load();
      loadTimeline();
    } catch (e) {
      setError(e.message);
    } finally {
      setPaying(false);
    }
  }

  if (error && !order) return <div className="c-page"><p className="c-error">{error}</p></div>;
  if (!order) return <div className="c-page"><div className="c-skeleton tall" /></div>;

  const status = live?.status || order.status;
  const needsPayment = status === 'PLACED' && !order.paid;
  const eta = live?.eta_seconds ?? order.eta?.seconds;
  const rider = live?.rider_location || order.rider_location;

  return (
    <div className="c-page c-order">
      <button className="c-link" onClick={() => navigate('/orders')}>← My orders</button>
      <div className="c-order-head">
        <div>
          <p className="c-muted">Order #{order.id.slice(0, 8).toUpperCase()}</p>
          <h1 className="c-title">{needsPayment ? 'Complete your payment' : HEADLINE[status]}</h1>
        </div>
        {!needsPayment && eta != null && status !== 'DELIVERED' && (
          <div className="c-eta c-rise">
            <b>{Math.max(1, Math.round(eta / 60))}</b><span>min</span>
            <small>estimated</small>
          </div>
        )}
      </div>

      {needsPayment && (
        <section className="c-card c-pad-card c-pay c-rise">
          <h3>Pay ₹{Number(order.total).toFixed(2)}</h3>
          {[['upi', '📱', 'UPI (demo)'], ['card', '💳', 'Credit / debit card (demo)'], ['wallet', '👛', 'Wallet (demo)']].map(([v, ic, t]) => (
            <label key={v} className={`c-pay-opt ${method === v ? 'on' : ''}`}>
              <input type="radio" name="pay" checked={method === v} onChange={() => setMethod(v)} /> <span>{ic}</span> {t}
            </label>
          ))}
          {error && <p className="c-error">{error}</p>}
          <button className="c-btn c-btn-primary" onClick={pay} disabled={paying}>{paying ? 'Processing…' : `Pay ₹${Number(order.total).toFixed(0)}`}</button>
          <p className="c-fine">Demo: a mock provider sends a signed payment webhook, verified exactly like a real one.</p>
        </section>
      )}

      {status !== 'CANCELLED' && !needsPayment && (
        <div className="c-stepper">
          {STEPS.map(([s, label, ic]) => (
            <div key={s} className={`c-step ${RANK[status] >= RANK[s] ? 'done' : ''} ${status === s ? 'now' : ''}`}>
              <span>{ic}</span><small>{label}</small>
            </div>
          ))}
        </div>
      )}

      {!needsPayment && status !== 'DELIVERED' && status !== 'CANCELLED' && (
        <section className="c-card c-map-card">
          <TrackMap pickup={order.pickup} drop={order.dropoff} rider={rider} />
          <div className="c-map-info">
            {order.rider_id || live?.rider_id
              ? <span>🛵 Your delivery partner is {status === 'READY' ? 'heading to the restaurant' : 'on the way to you'}</span>
              : <span>🔎 {status === 'READY' ? 'Finding the nearest delivery partner…' : 'A delivery partner will be assigned when the food is ready'}</span>}
            {live?.eta_note && <small className="c-muted">ETA is an estimate: {live.eta_note.replace('Estimate: ', '')}</small>}
          </div>
        </section>
      )}

      <div className="c-order-grid">
        <section className="c-card c-pad-card">
          <h3>Order summary</h3>
          {order.items.map((i, k) => (
            <div key={k} className="c-bill"><span>{i.quantity} × {i.name}</span><span>₹{Number(i.line_total).toFixed(0)}</span></div>
          ))}
          <div className="c-bill c-mt"><span>Item total</span><span>₹{Number(order.subtotal ?? order.total).toFixed(2)}</span></div>
          {Number(order.discount) > 0 && <div className="c-bill green"><span>Discount ({order.coupon_code})</span><span>−₹{Number(order.discount).toFixed(2)}</span></div>}
          {order.delivery_fee != null && <div className="c-bill"><span>Delivery fee</span><span>₹{Number(order.delivery_fee).toFixed(2)}</span></div>}
          {order.taxes != null && <div className="c-bill"><span>GST & charges</span><span>₹{Number(order.taxes).toFixed(2)}</span></div>}
          <div className="c-bill total"><span>{order.paid ? 'Paid' : 'To pay'}</span><span>₹{Number(order.total).toFixed(2)}</span></div>
        </section>
        <section className="c-card c-pad-card">
          <h3>Timeline</h3>
          <ol className="c-timeline">
            {events.map((e, k) => (
              <li key={k}><b>{e.to_status.replaceAll('_', ' ').toLowerCase()}</b><small>{new Date(e.at).toLocaleTimeString()}</small></li>
            ))}
          </ol>
          <button className="c-btn c-btn-outline" onClick={() => navigate(`/help?order=${order.id}`)}>💬 Help with this order</button>
        </section>
      </div>
    </div>
  );
}
