import { useEffect, useState } from 'react';
import { api } from '../api.js';
import { navigate } from '../customer/router.js';

const money = v => `₹${Number(v || 0).toLocaleString('en-IN', { maximumFractionDigits: 0 })}`;
const nice = s => s.replaceAll('_', ' ').toLowerCase();

// KPIs are stat tiles (not charts). Orders per hour: one series -> one hue, no legend, tooltip per bar.
// Status and delay reasons: horizontal bars sorted by size. Text is ink, never the bar colour.
export default function Overview({ token, includeTest }) {
  const [data, setData] = useState(null);
  const [error, setError] = useState('');
  const [updated, setUpdated] = useState(null);

  useEffect(() => {
    let alive = true;
    const load = () => api(`/api/admin/stats?include_test=${includeTest}`, { token })
      .then(d => { if (alive) { setData(d); setUpdated(new Date()); setError(''); } })
      .catch(e => alive && setError(e.message));
    load();
    const t = setInterval(load, 5000); // live: refresh every 5 s
    return () => { alive = false; clearInterval(t); };
  }, [token, includeTest]);

  if (error) return <p className="a-error">{error}</p>;
  if (!data) return <div className="a-skel" />;
  const { today, counts, safety, delays } = data;
  const statusRows = Object.entries(safety.orders_by_status || {}).sort((a, b) => b[1] - a[1]);
  const delayRows = Object.entries(delays.by_reason || {}).sort((a, b) => b[1] - a[1]);

  return (
    <div className="a-grid">
      <section className="a-tiles">
        <Tile label="Orders today" value={today.orders_today} to="/admin/orders?today=1" />
        <Tile label="Revenue today (paid)" value={money(today.revenue_today)} to="/admin/payments" />
        <Tile label="Active orders" value={counts.active_orders} to="/admin/orders?status=ACTIVE" />
        <Tile label="Delivered today" value={today.delivered_today} to="/admin/orders?status=DELIVERED&today=1" />
        <Tile label="Avg delivery time" value={today.avg_delivery_minutes == null ? '—' : `${today.avg_delivery_minutes} min`} to="/admin/orders?status=DELIVERED" />
        <Tile label="Waiting for a rider (READY)" value={today.p50_ready_to_offer_ms == null ? '—' : `p50 ${today.p50_ready_to_offer_ms} ms`} to="/admin/orders?status=READY" />
        <Tile label="Riders online / busy" value={`${counts.online_riders} / ${counts.busy_riders}`} to="/admin/riders?busy=1" />
        <Tile label="Restaurants" value={counts.restaurants} to="/admin/restaurants" />
        <Tile label="Customers" value={counts.customers} to="/admin/customers" />
        <Tile label="All riders" value={counts.riders} to="/admin/riders" />
      </section>

      <section className="a-card a-wide">
        <div className="a-card-head"><h3>Orders per hour (last 24 h)</h3><small>{updated && `updated ${updated.toLocaleTimeString()}`}</small></div>
        <HourBars rows={data.orders_per_hour} />
      </section>

      <section className={`a-card a-safety ${safety.ok ? 'ok' : 'bad'}`}>
        <h3>{safety.ok ? '✅ All safety checks pass' : '⚠️ Safety check failing'}</h3>
        {Object.entries(safety.checks).map(([k, v]) => (
          <div key={k} className="a-check"><span>{v === 0 ? '✔' : '✖'} {nice(k)}</span><b>{v}</b></div>
        ))}
        <small>Double assignment and capacity rules, checked against live data.</small>
      </section>

      <section className="a-card">
        <h3>Orders by status</h3>
        <HBars rows={statusRows} />
      </section>

      <section className="a-card">
        <h3>Delay reasons (open + last 24 h)</h3>
        <HBars rows={delayRows} />
      </section>
    </div>
  );
}

/** A KPI card; clicking it opens the list behind the number, already filtered. */
function Tile({ label, value, to }) {
  return (
    <button type="button" className="a-tile a-tile-link" onClick={() => navigate(to)} title="Open the list">
      <small>{label}</small>
      <b>{value}</b>
      <span className="a-tile-go">View →</span>
    </button>
  );
}

/** Vertical bars, one per hour. 4px rounded tops, 2px gaps, tooltip on hover via title. */
function HourBars({ rows }) {
  const byHour = new Map(rows.map(r => [new Date(r.hour).getHours(), r.orders]));
  const now = new Date().getHours();
  const hours = Array.from({ length: 24 }, (_, i) => (now + 1 + i) % 24);
  const max = Math.max(1, ...rows.map(r => r.orders));
  return (
    <div className="a-hours" role="img" aria-label="Orders per hour for the last 24 hours">
      {hours.map(h => {
        const v = byHour.get(h) || 0;
        return (
          <div key={h} className="a-hour" title={`${String(h).padStart(2, '0')}:00 · ${v} orders`}>
            <div className="a-hour-bar" style={{ height: `${(v / max) * 100}%` }} />
            <small>{h % 3 === 0 ? String(h).padStart(2, '0') : ''}</small>
          </div>
        );
      })}
    </div>
  );
}

function HBars({ rows }) {
  const max = Math.max(1, ...rows.map(r => r[1]));
  if (!rows.length) return <p className="a-muted">No data yet.</p>;
  return (
    <div className="a-hbars">
      {rows.map(([k, v]) => (
        <div key={k} className="a-hbar" title={`${nice(k)}: ${v}`}>
          <span>{nice(k)}</span>
          <div><i style={{ width: `${(v / max) * 100}%` }} /></div>
          <b>{v}</b>
        </div>
      ))}
    </div>
  );
}
