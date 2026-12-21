import { useEffect, useState } from 'react';
import { api } from '../api.js';

const STATUSES = ['', 'PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED'];
const nice = s => (s || '').replaceAll('_', ' ').toLowerCase();

export default function OrdersTab({ token, includeTest }) {
  const [status, setStatus] = useState('');
  const [q, setQ] = useState('');
  const [rows, setRows] = useState(null);
  const [open, setOpen] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    let alive = true;
    const qs = new URLSearchParams({ include_test: includeTest, limit: 100 });
    if (status) qs.set('status', status);
    if (q.trim()) qs.set('q', q.trim());
    const load = () => api(`/api/admin/orders?${qs}`, { token }).then(r => alive && setRows(r.orders)).catch(e => alive && setError(e.message));
    const t = setTimeout(load, 250); // small debounce while typing
    const live = setInterval(load, 5000);
    return () => { alive = false; clearTimeout(t); clearInterval(live); };
  }, [token, includeTest, status, q]);

  return (
    <div>
      <div className="a-filters">
        {STATUSES.map(s => (
          <button key={s || 'all'} className={status === s ? 'on' : ''} onClick={() => setStatus(s)}>{s ? nice(s) : 'all'}</button>
        ))}
        <input placeholder="Search order id, customer, phone, restaurant" value={q} onChange={e => setQ(e.target.value)} maxLength={60} />
      </div>
      {error && <p className="a-error">{error}</p>}
      <div className="a-card a-table-wrap">
        <table className="a-table">
          <thead><tr><th>Order</th><th>Status</th><th>Customer</th><th>Restaurant</th><th>Rider</th><th>Total</th><th>Placed</th></tr></thead>
          <tbody>
            {rows?.map(o => (
              <tr key={o.id} onClick={() => setOpen(o.id)}>
                <td><code>#{o.id.slice(0, 8).toUpperCase()}</code>{o.is_demo && <span className="a-pill">demo</span>}{o.test && <span className="a-pill gray">test</span>}</td>
                <td><span className={`a-status s-${o.status}`}>{nice(o.status)}</span>{!o.paid && o.status === 'PLACED' && <small className="a-muted"> unpaid</small>}</td>
                <td>{o.customer}<small className="a-muted"> {o.phone || ''}</small></td>
                <td>{o.restaurant}</td>
                <td>{o.rider || <span className="a-muted">—</span>}</td>
                <td>₹{Number(o.total).toFixed(2)}</td>
                <td>{new Date(o.created_at).toLocaleString()}</td>
              </tr>
            ))}
          </tbody>
        </table>
        {rows?.length === 0 && <p className="a-muted a-pad">No orders match.</p>}
      </div>
      {open && <OrderDrawer id={open} token={token} onClose={() => setOpen(null)} />}
    </div>
  );
}

/** Everything about one order, including "why this rider?". */
function OrderDrawer({ id, token, onClose }) {
  const [d, setD] = useState(null);
  useEffect(() => { api(`/api/admin/orders/${id}`, { token }).then(setD).catch(() => {}); }, [id, token]);

  return (
    <div className="a-drawer-back" onClick={onClose}>
      <aside className="a-drawer" onClick={e => e.stopPropagation()}>
        <button className="a-close" onClick={onClose} aria-label="Close">✕</button>
        {!d ? <div className="a-skel" /> : (
          <>
            <h2>Order #{d.order.id.slice(0, 8).toUpperCase()} <span className={`a-status s-${d.order.status}`}>{nice(d.order.status)}</span></h2>
            <p className="a-muted">{d.people.customer} ({d.people.phone || 'no phone'}) · {d.people.restaurant} · rider: {d.people.rider || '—'}</p>
            <div className="a-kv">
              <span>Total</span><b>₹{Number(d.order.total).toFixed(2)} {d.order.paid ? '(paid)' : '(unpaid)'}</b>
              <span>Items</span><b>{d.order.items.map(i => `${i.quantity}× ${i.name}`).join(', ')}</b>
              <span>Bill</span><b>subtotal ₹{d.order.subtotal} · discount ₹{d.order.discount} · fee ₹{d.order.delivery_fee} · tax ₹{d.order.taxes}</b>
              <span>ETA</span><b>{d.order.eta ? `${Math.round(d.order.eta.seconds / 60)} min (${d.order.eta.phase})` : '—'}</b>
            </div>
            <h3>Timeline</h3>
            <ol className="a-timeline">{d.timeline.map((e, i) => <li key={i}><b>{nice(e.to_status)}</b> <span>{e.actor_role.toLowerCase()}</span> <small>{new Date(e.at).toLocaleTimeString()}</small>{e.note && <em> — {e.note}</em>}</li>)}</ol>
            <h3>Offers</h3>
            {d.offers.length === 0 ? <p className="a-muted">No offers yet.</p> : (
              <table className="a-table small"><thead><tr><th>Rider</th><th>Status</th><th>Distance</th><th>Offered</th></tr></thead>
                <tbody>{d.offers.map(o => <tr key={o.id}><td>{o.rider}</td><td>{nice(o.status)}</td><td>{Math.round(o.distance_m)} m</td><td>{new Date(o.created_at).toLocaleTimeString()}</td></tr>)}</tbody></table>
            )}
            <h3>Why this rider? (dispatch log)</h3>
            {d.decisions.length === 0 ? <p className="a-muted">No dispatch yet.</p> : d.decisions.map(dec => (
              <details key={dec.id} className="a-decision" open={dec === d.decisions[d.decisions.length - 1]}>
                <summary>{new Date(dec.at).toLocaleTimeString()} · {nice(dec.outcome)} · radius {dec.radius_m} m · {dec.detail.online_nearby} online nearby</summary>
                <table className="a-table small"><thead><tr><th>Rider</th><th>Distance</th><th>Load</th><th>Reason</th></tr></thead>
                  <tbody>{dec.detail.candidates.map(c => <tr key={c.rider_id} className={c.reason === 'chosen' ? 'chosen' : ''}><td>{c.rider_id.slice(0, 8)}</td><td>{c.distance_m} m</td><td>{c.load}/{c.capacity}</td><td>{c.reason}</td></tr>)}</tbody></table>
              </details>
            ))}
            <h3>Payments</h3>
            {d.payments.length === 0 ? <p className="a-muted">No payment events.</p> : d.payments.map(p => (
              <p key={p.event_id} className="a-muted"><code>{p.event_id}</code> · {p.type} · ₹{p.amount} · {nice(p.outcome)} · {new Date(p.received_at).toLocaleTimeString()}</p>
            ))}
          </>
        )}
      </aside>
    </div>
  );
}
