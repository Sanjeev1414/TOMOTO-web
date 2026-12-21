import { useEffect, useState } from 'react';
import { api } from '../api.js';
import { navigate } from './router.js';
import { EmptyState } from './Layout.jsx';

const LABEL = {
  PLACED: ['Awaiting payment', 'gray'], ACCEPTED: ['Preparing', 'amber'], READY: ['Ready', 'amber'],
  PICKED_UP: ['On the way', 'blue'], DELIVERED: ['Delivered', 'green'], CANCELLED: ['Cancelled', 'red'],
};

export default function OrdersPage({ token }) {
  const [orders, setOrders] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    api('/api/orders/mine', { token }).then(r => setOrders(r.orders)).catch(e => setError(e.message));
  }, [token]);

  if (error) return <div className="c-page"><p className="c-error">{error}</p></div>;
  if (!orders) return <div className="c-page c-narrow-wide"><div className="c-skeleton" /></div>;
  if (!orders.length) {
    return <EmptyState icon="📦" title="No orders yet" text="Your orders and live tracking will show up here."
                       action={<button className="c-btn c-btn-primary c-btn-inline" onClick={() => navigate('/')}>Order something</button>} />;
  }

  return (
    <div className="c-page c-narrow-wide">
      <h1 className="c-title">My orders</h1>
      {orders.map((o, i) => {
        const [label, tone] = o.status === 'PLACED' && o.paid ? ['Waiting for restaurant', 'amber'] : LABEL[o.status];
        const active = !['DELIVERED', 'CANCELLED'].includes(o.status);
        return (
          <article key={o.id} className="c-card c-order-card c-rise" style={{ animationDelay: `${i * 40}ms` }}>
            <div className="c-order-card-top">
              <span className="c-cart-rest-emoji">{o.restaurant.emoji}</span>
              <div>
                <h3>{o.restaurant.name}</h3>
                <p className="c-muted">#{o.id.slice(0, 8).toUpperCase()} · {new Date(o.created_at).toLocaleString()}</p>
              </div>
              <span className={`c-status ${tone}`}>{label}</span>
            </div>
            <p className="c-order-items">{o.item_summary}</p>
            <div className="c-order-card-bottom">
              <b>₹{Number(o.total).toFixed(2)}</b>
              <button className={`c-btn c-btn-inline ${active ? 'c-btn-primary' : 'c-btn-outline'}`} onClick={() => navigate(`/orders/${o.id}`)}>
                {o.status === 'PLACED' && !o.paid ? 'Pay now' : active ? 'Track order' : 'View details'}
              </button>
            </div>
          </article>
        );
      })}
    </div>
  );
}
