import { useEffect, useState } from 'react';
import { api } from '../api.js';
import { Pager, YearSelect, query, usePagedList } from './Tables.jsx';

const STATUSES = ['', 'ACTIVE', 'PLACED', 'ACCEPTED', 'READY', 'PICKED_UP', 'DELIVERED', 'CANCELLED'];
const nice = s => (s || '').replaceAll('_', ' ').toLowerCase();

// Filters can arrive from a dashboard card: /admin/orders?status=DELIVERED&today=1
export default function OrdersTab({ token, includeTest }) {
  const [status, setStatus] = useState(() => (STATUSES.includes(query('status')) ? query('status') : ''));
  const [today, setToday] = useState(query('today') === '1');
  const [year, setYear] = useState('');
  const [q, setQ] = useState('');
  const [search, setSearch] = useState('');
  const [open, setOpen] = useState(null);

  useEffect(() => { // small debounce while typing
    const t = setTimeout(() => setSearch(q.trim()), 300);
    return () => clearTimeout(t);
  }, [q]);

  const qs = new URLSearchParams({ include_test: includeTest, today });
  if (status) qs.set('status', status);
  if (search) qs.set('q', search);
  if (year) qs.set('year', year);
  const list = usePagedList(`/api/admin/orders?${qs}`, 'orders', token);
  const rows = list.rows;

  return (
    <div>
      <div className="a-filters">
        {STATUSES.map(s => (
          <button key={s || 'all'} className={status === s ? 'on' : ''} onClick={() => setStatus(s)}>{s ? nice(s) : 'all'}</button>
        ))}
        <button className={today ? 'on' : ''} onClick={() => setToday(t => !t)}>📅 today only</button>
        <YearSelect token={token} value={year} onChange={setYear} />
        <input placeholder="Search order id, customer, phone, restaurant" value={q} onChange={e => setQ(e.target.value)} maxLength={60} />
      </div>
      {list.error && <p className="a-error">{list.error}</p>}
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
        <Pager page={list.page} totalPages={list.totalPages} total={list.total} onPage={list.setPage} />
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
