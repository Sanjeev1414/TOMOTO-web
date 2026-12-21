import { useEffect, useMemo, useState } from 'react';
import { api } from '../api.js';
import MapView from '../MapView.jsx';

// Fake riders/orders for public visitors: they never see real data.
function demoData(tick) {
  const c = [12.9716, 77.5946];
  const riders = Array.from({ length: 25 }, (_, i) => ({
    rider_id: `demo-${i}`,
    lat: c[0] + Math.sin(i * 1.7 + tick / 10) * 0.02,
    lng: c[1] + Math.cos(i * 2.3 + tick / 12) * 0.02,
  }));
  const orders = Array.from({ length: 8 }, (_, i) => ({
    id: `demo-order-${i}`, status: ['READY', 'PICKED_UP', 'ACCEPTED'][i % 3],
    pickup_lat: c[0] + Math.sin(i) * 0.015, pickup_lng: c[1] + Math.cos(i) * 0.015,
    drop_lat: c[0] + Math.sin(i + 2) * 0.02, drop_lng: c[1] + Math.cos(i + 2) * 0.02,
  }));
  return { riders, orders };
}

export default function OpsView({ adminToken }) {
  const [invariants, setInvariants] = useState(null);
  const [mapData, setMapData] = useState({ riders: [], orders: [] });
  const [delays, setDelays] = useState(null);
  const [selectedOrder, setSelectedOrder] = useState('');
  const [decisions, setDecisions] = useState([]);
  const [tick, setTick] = useState(0);
  const [error, setError] = useState('');

  // Poll every 3 s. Invariants are public; map, delays and decisions need the admin token.
  useEffect(() => {
    let alive = true;
    async function load() {
      try {
        const inv = await api('/api/ops/invariants');
        if (alive) setInvariants(inv);
        if (adminToken) {
          const [m, d] = await Promise.all([
            api('/api/ops/map', { token: adminToken }),
            api('/api/ops/delays', { token: adminToken }),
          ]);
          if (alive) { setMapData(m); setDelays(d); }
        }
        if (alive) setError('');
      } catch (e) {
        if (alive) setError(e.message);
      }
      if (alive) setTick(t => t + 1);
    }
    load();
    const id = setInterval(load, 3000);
    return () => { alive = false; clearInterval(id); };
  }, [adminToken]);

  useEffect(() => {
    if (!adminToken) return;
    const q = selectedOrder ? `?order_id=${encodeURIComponent(selectedOrder)}` : '';
    api(`/api/ops/decisions${q}`, { token: adminToken }).then(r => setDecisions(r.decisions)).catch(e => setError(e.message));
  }, [adminToken, selectedOrder, tick]);

  const shown = useMemo(() => (adminToken ? mapData : demoData(tick)), [adminToken, mapData, tick]);
  const checks = invariants?.checks || {};

  return (
    <div className="ops">
      <section className="cards">
        <div className={`card ${invariants?.ok ? 'good' : 'bad'}`}>
          <h3>Safety invariants</h3>
          {Object.entries(checks).map(([k, v]) => (
            <div key={k} className="row"><span>{k.replaceAll('_', ' ')}</span><b>{v}</b></div>
          ))}
          <small>{invariants ? `all zero = ${invariants.ok}` : 'loading...'}</small>
        </div>
        <div className="card">
          <h3>Live</h3>
          <div className="row"><span>online riders</span><b>{invariants?.online_riders ?? '-'}</b></div>
          <div className="row"><span>open dispatch jobs</span><b>{invariants?.open_dispatch_jobs ?? '-'}</b></div>
          <div className="row"><span>SSE connections</span><b>{invariants?.open_sse_connections ?? '-'}</b></div>
          {Object.entries(invariants?.orders_by_status || {}).map(([k, v]) => (
            <div key={k} className="row"><span>{k.toLowerCase()}</span><b>{v}</b></div>
          ))}
        </div>
        <div className="card">
          <h3>Delay reasons</h3>
          {delays ? Object.entries(delays.by_reason).map(([k, v]) => (
            <div key={k} className="row"><span>{k.replaceAll('_', ' ').toLowerCase()}</span><b>{v}</b></div>
          )) : <small>admin only</small>}
        </div>
      </section>

      {!adminToken && <p className="demo">Demo mode: the map shows generated data. Log in as admin to see live riders.</p>}
      {error && <p className="error">{error}</p>}
      <MapView riders={shown.riders} orders={shown.orders} onOrderClick={id => adminToken && setSelectedOrder(id)} />

      {adminToken && (
        <section className="decisions">
          <h3>Why this rider? {selectedOrder && <button onClick={() => setSelectedOrder('')}>show latest</button>}</h3>
          <input placeholder="order id (or click an order line on the map)" value={selectedOrder}
                 onChange={e => setSelectedOrder(e.target.value.trim())} />
          {decisions.slice(0, 10).map(d => (
            <details key={d.id}>
              <summary>
                {new Date(d.at).toLocaleTimeString()} - order {String(d.order_id).slice(0, 8)} - {d.outcome}
                {d.chosen_rider_id && ` -> rider ${String(d.chosen_rider_id).slice(0, 8)}`} (radius {d.radius_m} m)
              </summary>
              <table>
                <thead><tr><th>rider</th><th>distance</th><th>load</th><th>reason</th></tr></thead>
                <tbody>
                  {(d.detail?.candidates || []).map(c => (
                    <tr key={c.rider_id} className={c.reason === 'chosen' ? 'chosen' : ''}>
                      <td>{String(c.rider_id).slice(0, 8)}</td><td>{c.distance_m} m</td>
                      <td>{c.load}/{c.capacity}</td><td>{c.reason}</td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </details>
          ))}
        </section>
      )}
    </div>
  );
}
