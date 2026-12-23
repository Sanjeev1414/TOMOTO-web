import { useEffect, useState } from 'react';
import { api } from '../api.js';

const money = v => `₹${Number(v || 0).toLocaleString('en-IN', { maximumFractionDigits: 2 })}`;

/**
 * Loads ONE page (10 rows) of a list from the admin API and refreshes it every 5 s.
 * The server does the paging (LIMIT/OFFSET + COUNT), so the browser never downloads the whole table.
 * Changing a filter (url) jumps back to page 1.
 */
export function usePagedList(url, key, token) {
  const [page, setPage] = useState(1);
  const [data, setData] = useState(null);
  const [error, setError] = useState('');
  useEffect(() => { setPage(1); }, [url]);
  useEffect(() => {
    let alive = true;
    const sep = url.includes('?') ? '&' : '?';
    const load = () => api(`${url}${sep}page=${page}&size=10`, { token })
      .then(r => { if (alive) { setData(r); setError(''); } })
      .catch(e => alive && setError(e.message));
    load();
    const t = setInterval(load, 5000);
    return () => { alive = false; clearInterval(t); };
  }, [url, page, token]);
  return { rows: data?.[key] ?? null, total: data?.total ?? 0, totalPages: data?.total_pages ?? 1, page, setPage, error };
}

/** "Showing 11–20 of 57" + Prev / page numbers / Next. */
export function Pager({ page, totalPages, total, onPage, size = 10 }) {
  if (!total) return null;
  const from = (page - 1) * size + 1;
  const to = Math.min(total, page * size);
  const pages = [];
  for (let p = Math.max(1, page - 2); p <= Math.min(totalPages, page + 2); p++) pages.push(p);
  return (
    <nav className="a-pager" aria-label="Pages">
      <span>Showing <b>{from}–{to}</b> of <b>{total}</b></span>
      <div>
        <button disabled={page <= 1} onClick={() => onPage(page - 1)}>‹ Prev</button>
        {pages[0] > 1 && <><button onClick={() => onPage(1)}>1</button>{pages[0] > 2 && <i>…</i>}</>}
        {pages.map(p => <button key={p} className={p === page ? 'on' : ''} aria-current={p === page ? 'page' : undefined} onClick={() => onPage(p)}>{p}</button>)}
        {pages[pages.length - 1] < totalPages && <>{pages[pages.length - 1] < totalPages - 1 && <i>…</i>}<button onClick={() => onPage(totalPages)}>{totalPages}</button></>}
        <button disabled={page >= totalPages} onClick={() => onPage(page + 1)}>Next ›</button>
      </div>
    </nav>
  );
}

function Table({ head, list, render, empty }) {
  const { rows, page, totalPages, total, setPage } = list;
  return (
    <div className="a-card a-table-wrap">
      <table className="a-table">
        <thead><tr>{head.map(h => <th key={h}>{h}</th>)}</tr></thead>
        <tbody>{rows?.map(render)}</tbody>
      </table>
      {rows?.length === 0 && <p className="a-muted a-pad">{empty}</p>}
      <Pager page={page} totalPages={totalPages} total={total} onPage={setPage} />
    </div>
  );
}

/** Year filter: "All years" or one year that has data (from /api/admin/years, newest first). */
export function YearSelect({ token, value, onChange }) {
  const [years, setYears] = useState([]);
  useEffect(() => { api('/api/admin/years', { token }).then(r => setYears(r.years)).catch(() => {}); }, [token]);
  return (
    <select className="a-year" value={value} onChange={e => onChange(e.target.value)} aria-label="Year">
      <option value="">All years</option>
      {years.map(y => <option key={y} value={y}>{y}</option>)}
    </select>
  );
}

/** Filters that came from a dashboard card, e.g. /admin/riders?busy=1. */
export const query = name => new URLSearchParams(window.location.search).get(name);

const tags = r => <>{r.is_demo && <span className="a-pill">demo</span>}{r.test && <span className="a-pill gray">test</span>}</>;

const VEHICLE = { BIKE: '🏍️ Bike', SCOOTER: '🛵 Scooter', EV: '⚡ EV', CYCLE: '🚲 Cycle' };

export function RidersTab({ token, includeTest }) {
  const [busy, setBusy] = useState(query('busy') === '1');
  const list = usePagedList(`/api/admin/riders?include_test=${includeTest}&busy=${busy}`, 'riders', token);
  return (
    <>
      <div className="a-filters">
        <button className={!busy ? 'on' : ''} onClick={() => setBusy(false)}>all riders</button>
        <button className={busy ? 'on' : ''} onClick={() => setBusy(true)}>busy now</button>
      </div>
      {list.error && <p className="a-error">{list.error}</p>}
      <Table head={['Rider', 'Vehicle', 'Status', 'Load', 'Delivered today']} list={list} empty="No riders."
             render={r => (
               <tr key={r.id}>
                 <td>{r.name} {tags(r)}{r.phone && <small className="a-muted"> {r.phone}</small>}</td>
                 <td>{r.vehicle_type ? <>{VEHICLE[r.vehicle_type]} <small className="a-muted">{r.vehicle_number || ''}</small></> : <span className="a-muted">—</span>}</td>
                 <td>{r.online ? <span className="a-status s-DELIVERED">online</span> : <span className="a-status s-CANCELLED">offline</span>}</td>
                 <td><div className="a-load"><i style={{ width: `${(r.load / r.capacity) * 100}%` }} /></div> {r.load}/{r.capacity}</td>
                 <td>{r.delivered_today}</td>
               </tr>
             )} />
    </>
  );
}

export function RestaurantsTab({ token, includeTest }) {
  const list = usePagedList(`/api/admin/restaurants?include_test=${includeTest}`, 'restaurants', token);
  return (
    <>
      {list.error && <p className="a-error">{list.error}</p>}
      <Table head={['Restaurant', 'Cuisine', 'Area', 'Rating', 'Open orders', 'Orders today', 'Revenue today']} list={list} empty="No restaurants."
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
  const [year, setYear] = useState('');
  const list = usePagedList(`/api/admin/customers?include_test=${includeTest}${year ? `&year=${year}` : ''}`, 'customers', token);
  return (
    <>
      <div className="a-filters"><span className="a-filter-label">Joined in</span><YearSelect token={token} value={year} onChange={setYear} /></div>
      {list.error && <p className="a-error">{list.error}</p>}
      <Table head={['Customer', 'Phone', 'Email', 'Area', 'Orders', 'Spent', 'Joined']} list={list} empty="No customers yet."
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
  const [year, setYear] = useState('');
  const list = usePagedList(`/api/admin/payments${year ? `?year=${year}` : ''}`, 'payments', token);
  return (
    <>
      <div className="a-filters"><span className="a-filter-label">Received in</span><YearSelect token={token} value={year} onChange={setYear} /></div>
      {list.error && <p className="a-error">{list.error}</p>}
      <Table head={['Event', 'Order', 'Type', 'Amount', 'Outcome', 'Received']} list={list} empty="No payment events yet."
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
