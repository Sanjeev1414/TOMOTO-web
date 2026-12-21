import { useEffect, useState } from 'react';
import { api, apiUrl } from '../api.js';
import { navigate } from './router.js';
import TrackMap from './TrackMap.jsx';
import PaymentForm from './PaymentForm.jsx';
import { downloadInvoice } from './invoice.js';

const STEPS = [
  ['PLACED', 'Order placed', '🧾'],
  ['ACCEPTED', 'Preparing', '👨‍🍳'],
  ['READY', 'Ready for pickup', '🛍️'],
  ['PICKED_UP', 'On the way', '🛵'],
  ['DELIVERED', 'Delivered', '✅'],
];
const RANK = Object.fromEntries(STEPS.map(([s], i) => [s, i]));
const HEADLINE = {
  PLACED: 'Waiting for the restaurant', ACCEPTED: 'The restaurant is preparing your food', READY: 'Food is ready',
  PICKED_UP: 'Your order is on the way', DELIVERED: 'Delivered. Enjoy your meal!', CANCELLED: 'Order cancelled',
};

// Order page. Left (wide): payment, or live progress + map. Right (sticky): restaurant, bill, download, timeline.
export default function OrderPage({ id, session }) {
  const token = session.token;
  const [order, setOrder] = useState(null);
  const [restaurant, setRestaurant] = useState(null);
  const [live, setLive] = useState(null);
  const [events, setEvents] = useState([]);
  const [paying, setPaying] = useState(false);
  const [error, setError] = useState('');

  const load = () => api(`/api/orders/${id}`, { token }).then(setOrder).catch(e => setError(e.message));
  const loadTimeline = () => api(`/api/orders/${id}/timeline`, { token }).then(r => setEvents(r.events)).catch(() => {});

  useEffect(() => { load(); loadTimeline(); }, [id]);
  useEffect(() => {
    if (order?.restaurant_id && !restaurant) {
      api(`/api/restaurants/${order.restaurant_id}`).then(r => setRestaurant(r.restaurant)).catch(() => {});
    }
  }, [order?.restaurant_id]);

  // Live updates: snapshot first, then status / rider_assigned / location events (each with a new ETA).
  useEffect(() => {
    const es = new EventSource(apiUrl(`/api/orders/${id}/track?access_token=${encodeURIComponent(token)}`));
    const onEvent = ev => {
      setLive(JSON.parse(ev.data));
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
  const active = !needsPayment && status !== 'DELIVERED' && status !== 'CANCELLED';

  return (
    <div className="c-page c-order">
      <button className="c-link" onClick={() => navigate('/orders')}>← My orders</button>
      <div className="c-order-head">
        <div>
          <p className="c-muted">Order #{order.id.slice(0, 8).toUpperCase()} · {new Date(order.created_at).toLocaleString()}</p>
          <h1 className="c-title">{needsPayment ? 'Complete your payment' : HEADLINE[status]}</h1>
        </div>
        {active && eta != null && (
          <div className="c-eta c-rise"><b>{Math.max(1, Math.round(eta / 60))}</b><span>min</span><small>estimated</small></div>
        )}
      </div>

      <div className="c-order-layout">
        <div className="c-order-left">
          {needsPayment && <PaymentForm amount={order.total} busy={paying} error={error} onPay={pay} />}

          {!needsPayment && status !== 'CANCELLED' && (
            <section className="c-card c-pad-card">
              <div className="c-stepper">
                {STEPS.map(([s, label, ic]) => (
                  <div key={s} className={`c-step ${RANK[status] >= RANK[s] ? 'done' : ''} ${status === s ? 'now' : ''}`}>
                    <span>{ic}</span><small>{label}</small>
                  </div>
                ))}
              </div>
            </section>
          )}

          {active && (
            <section className="c-card c-map-card">
              <TrackMap pickup={order.pickup} drop={order.dropoff} rider={rider} />
              <div className="c-map-info">
                {order.rider_id || live?.rider_id
                  ? <span>🛵 Your delivery partner is {status === 'READY' ? 'heading to the restaurant' : 'on the way to you'}</span>
                  : <span>🔎 {status === 'READY' ? 'Finding the nearest delivery partner…' : 'A delivery partner will be assigned when the food is ready'}</span>}
                <small className="c-muted">ETA is an estimate (distance × 1.3 road factor at 25 km/h, plus remaining prep time).</small>
              </div>
            </section>
          )}

          {status === 'DELIVERED' && (
            <section className="c-card c-pad-card c-done c-rise">
              <span>🎉</span>
              <div>
                <h3>Delivered {order.delivered_at ? `at ${new Date(order.delivered_at).toLocaleTimeString()}` : ''}</h3>
                <p className="c-muted">Thanks for ordering with Tomato. Your bill is ready to download.</p>
              </div>
            </section>
          )}
        </div>

        <aside className="c-order-right">
          <section className="c-card c-pad-card">
            <div className="c-cart-rest">
              <span className="c-cart-rest-emoji">{restaurant?.emoji || '🍽️'}</span>
              <div>
                <h3 style={{ margin: 0 }}>{restaurant?.name || 'Your restaurant'}</h3>
                <p className="c-muted">{restaurant?.area || ''}</p>
              </div>
            </div>
            {order.items.map((i, k) => (
              <div key={k} className="c-bill"><span>{i.quantity} × {i.name}</span><span>₹{Number(i.line_total).toFixed(0)}</span></div>
            ))}
            <div className="c-bill c-mt"><span>Item total</span><span>₹{Number(order.subtotal ?? order.total).toFixed(2)}</span></div>
            {Number(order.discount) > 0 && <div className="c-bill green"><span>Discount ({order.coupon_code})</span><span>−₹{Number(order.discount).toFixed(2)}</span></div>}
            <div className="c-bill"><span>Delivery fee</span><span>₹{Number(order.delivery_fee || 0).toFixed(2)}</span></div>
            <div className="c-bill"><span>GST & charges</span><span>₹{Number(order.taxes || 0).toFixed(2)}</span></div>
            <div className="c-bill total"><span>{order.paid ? 'Paid' : 'To pay'}</span><span>₹{Number(order.total).toFixed(2)}</span></div>
            {order.paid && (
              <button className="c-btn c-btn-outline"
                      onClick={() => downloadInvoice({ order, restaurantName: restaurant?.name, customer: session.user, address: session.address })}>
                ⬇ Download bill (PDF)
              </button>
            )}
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
        </aside>
      </div>
    </div>
  );
}
