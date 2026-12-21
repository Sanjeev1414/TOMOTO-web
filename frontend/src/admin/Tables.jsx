import { useEffect, useState } from 'react';
import { api } from '../api.js';

const money = v => `₹${Number(v || 0).toLocaleString('en-IN', { maximumFractionDigits: 2 })}`;

/** Loads a list from the admin API and refreshes it every 5 s. */
function useList(url, key, token) {
  const [rows, setRows] = useState(null);
  const [error, setError] = useState('');
  useEffect(() => {
    let alive = true;
    const load = () => api(url, { token }).then(r => alive && setRows(r[key])).catch(e => alive && setError(e.message));
    load();
    const t = setInterval(load, 5000);
    return () => { alive = false; clearInterval(t); };
  }, [url, key, token]);
  return { rows, error };
}

function Table({ head, rows, render, empty }) {
  return (
    <div className="a-card a-table-wrap">
      <table className="a-table">
        <thead><tr>{head.map(h => <th key={h}>{h}</th>)}</tr></thead>
        <tbody>{rows?.map(render)}</tbody>
      </table>
      {rows?.length === 0 && <p className="a-muted a-pad">{empty}</p>}
    </div>
  );
}

const tags = r => <>{r.is_demo && <span className="a-pill">demo</span>}{r.test && <span className="a-pill gray">test</span>}</>;

export function RidersTab({ token, includeTest }) {
  const { rows, error } = useList(`/api/admin/riders?include_test=${includeTest}`, 'riders', token);
  return (
    <>
      {error && <p className="a-error">{error}</p>}
      <Table head={['Rider', 'Status', 'Load', 'Delivered today']} rows={rows} empty="No riders."
             render={r => (
               <tr key={r.id}>
                 <td>{r.name} {tags(r)}</td>
                 <td>{r.online ? <span className="a-status s-DELIVERED">online</span> : <span className="a-status s-CANCELLED">offline</span>}</td>
                 <td><div className="a-load"><i style={{ width: `${(r.load / r.capacity) * 100}%` }} /></div> {r.load}/{r.capacity}</td>
                 <td>{r.delivered_today}</td>
               </tr>
             )} />
    </>
  );
}

export function RestaurantsTab({ token, includeTest }) {
  const { rows, error } = useList(`/api/admin/restaurants?include_test=${includeTest}`, 'restaurants', token);
  return (
    <>
      {error && <p className="a-error">{error}</p>}
      <Table head={['Restaurant', 'Cuisine', 'Area', 'Rating', 'Open orders', 'Orders today', 'Revenue today']} rows={rows} empty="No restaurants."
             render={r => (
               <tr key={r.id}>
                 <td>{r.name} {tags(r)}</td><td>{r.cuisine || '—'}</td><td>{r.area || '—'}</td>
                 <td>{r.rating ?? '—'}</td><td>{r.open_orders}</td><td>{r.orders_today}</td><td>{money(r.revenue_today)}</td>
               </tr>
             )} />
    </>
  );
}

export function CustomersTab({ token, includeTest }) {
  const { rows, error } = useList(`/api/admin/customers?include_test=${includeTest}`, 'customers', token);
  return (
    <>
      {error && <p className="a-error">{error}</p>}
      <Table head={['Customer', 'Phone', 'Email', 'Area', 'Orders', 'Spent', 'Joined']} rows={rows} empty="No customers yet."
             render={c => (
               <tr key={c.id}>
                 <td>{c.name} {tags(c)}</td><td>{c.phone || '—'}</td><td>{c.email || '—'}</td><td>{c.area || '—'}</td>
                 <td>{c.orders}</td><td>{money(c.spent)}</td><td>{new Date(c.created_at).toLocaleDateString()}</td>
               </tr>
             )} />
    </>
  );
}

export function PaymentsTab({ token }) {
  const { rows, error } = useList('/api/admin/payments', 'payments', token);
  return (
    <>
      {error && <p className="a-error">{error}</p>}
      <Table head={['Event', 'Order', 'Type', 'Amount', 'Outcome', 'Received']} rows={rows} empty="No payment events yet."
             render={p => (
               <tr key={p.event_id}>
                 <td><code>{p.event_id}</code></td><td><code>#{String(p.order_id).slice(0, 8).toUpperCase()}</code></td>
                 <td>{p.type}</td><td>{money(p.amount)}</td>
                 <td><span className={`a-status ${p.outcome === 'PAID' ? 's-DELIVERED' : 's-PLACED'}`}>{p.outcome.toLowerCase()}</span></td>
                 <td>{new Date(p.received_at).toLocaleString()}</td>
               </tr>
             )} />
    </>
  );
}
