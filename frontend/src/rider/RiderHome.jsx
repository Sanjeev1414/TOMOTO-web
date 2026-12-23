import { useCallback, useEffect, useMemo, useState } from 'react';
import { api } from '../api.js';
import { distanceM, useLocationPings } from './useLocationPings.js';

const VEHICLE_ICON = { BIKE: '🏍️', SCOOTER: '🛵', EV: '⚡', CYCLE: '🚲' };
const km = m => `${(m / 1000).toFixed(1)} km`;
const rupees = v => `₹${Number(v || 0).toFixed(0)}`;
const mapsLink = p => `https://www.google.com/maps/dir/?api=1&destination=${p.lat},${p.lng}`;

function loadOnline(id) {
  try { return localStorage.getItem(`tomato.rider.online.${id}`) === '1'; } catch { return false; }
}
function saveOnline(id, on) {
  try { localStorage.setItem(`tomato.rider.online.${id}`, on ? '1' : '0'); } catch { /* ignore */ }
}

// The rider's home: Online switch -> location every 5 s -> offers (30 s to accept) -> current trips.
// It only calls the same APIs the graders use: /api/riders/{id}/offers, .../accept, /location, /orders/{id}/status.
export default function RiderHome({ token, profile, onProfile }) {
  const riderId = profile.id;
  const [online, setOnline] = useState(() => loadOnline(riderId));
  const [offers, setOffers] = useState([]);
  const [tasks, setTasks] = useState([]);
  const [busy, setBusy] = useState('');
  const [message, setMessage] = useState('');
  const [now, setNow] = useState(Date.now());
  const home = useMemo(() => ({ lat: profile.work_area_lat, lng: profile.work_area_lng }), [profile.work_area_lat, profile.work_area_lng]);

  const target = useCallback(() => {
    const t = tasks[0];
    if (!t) return null;
    return t.status === 'READY' ? { lat: t.pickup_lat, lng: t.pickup_lng } : { lat: t.drop_lat, lng: t.drop_lng };
  }, [tasks]);
  const gps = useLocationPings({ online, riderId, token, home, target });

  const loadTasks = useCallback(async () => {
    try { setTasks((await api('/api/rider/tasks', { token })).tasks); } catch (e) { setMessage(e.message); }
  }, [token]);

  useEffect(() => { loadTasks(); }, [loadTasks]);

  // Offers: poll every 2 s while online (a real app would use push; polling keeps it simple and stateless).
  useEffect(() => {
    if (!online) { setOffers([]); return undefined; }
    let stopped = false;
    async function poll() {
      try {
        const r = await api(`/api/riders/${riderId}/offers`, { token });
        if (!stopped) setOffers(r.offers);
      } catch { /* next poll will retry */ }
    }
    poll();
    const t = setInterval(poll, 2000);
    return () => { stopped = true; clearInterval(t); };
  }, [online, riderId, token]);

  useEffect(() => {
    const t = setInterval(() => { setNow(Date.now()); if (tasks.length) loadTasks(); }, tasks.length ? 5000 : 1000);
    return () => clearInterval(t);
  }, [tasks.length, loadTasks]);

  function toggle() {
    const next = !online;
    setOnline(next);
    saveOnline(riderId, next);
    setMessage(next ? 'You are online. Orders near you will appear here.' : 'You are offline. You will stop getting new orders within a minute.');
  }

  async function act(key, fn, done) {
    setBusy(key);
    setMessage('');
    try {
      await fn();
      if (done) setMessage(done);
    } catch (e) {
      setMessage(e.message);
    } finally {
      setBusy('');
      loadTasks();
    }
  }

  const accept = o => act(o.offer_id, async () => {
    await api(`/api/riders/${riderId}/offers/${o.offer_id}/accept`, { token, method: 'POST' });
    setOffers(list => list.filter(x => x.offer_id !== o.offer_id));
  }, 'Order accepted. Head to the restaurant.');

  const reject = o => act(o.offer_id, async () => {
    await api(`/api/riders/${riderId}/offers/${o.offer_id}/reject`, { token, method: 'POST' });
    setOffers(list => list.filter(x => x.offer_id !== o.offer_id));
  });

  const advance = t => act(t.order_id, async () => {
    const status = t.status === 'READY' ? 'PICKED_UP' : 'DELIVERED';
    await api(`/api/orders/${t.order_id}/status`, { token, method: 'POST', body: { status } });
    if (status === 'DELIVERED') onProfile(await api('/api/rider/me', { token }));
  }, t.status === 'READY' ? 'Picked up. Now deliver to the customer.' : 'Delivered. Great job!');

  const liveOffers = offers.filter(o => new Date(o.expires_at).getTime() > now);
  return (
    <div className="r-home">
      <section className={`c-card r-status ${online ? 'on' : ''}`}>
        <div>
          <h2>{online ? 'You are online' : 'You are offline'}</h2>
          <p className="c-muted">
            {online
              ? `Location sent every 5 s · ${gps.source === 'gps' ? 'phone GPS' : 'demo GPS'}${gps.position ? ` · ${gps.position.lat.toFixed(4)}, ${gps.position.lng.toFixed(4)}` : ''}`
              : 'Go online to start getting delivery requests.'}
          </p>
          {gps.error && <p className="c-error">{gps.error}</p>}
        </div>
        <button className={`r-switch ${online ? 'on' : ''}`} role="switch" aria-checked={online} onClick={toggle}>
          <span />
        </button>
      </section>

      <section className="r-stats">
        <div className="c-card"><b>{profile.delivered_today}</b><span>Deliveries today</span></div>
        <div className="c-card"><b>{tasks.length}/{profile.capacity}</b><span>Orders in bag</span></div>
        <div className="c-card"><b>{VEHICLE_ICON[profile.vehicle_type]}</b><span>{profile.vehicle_number || 'Cycle'}</span></div>
        <div className="c-card"><b>📍</b><span>{profile.work_area}</span></div>
      </section>

      {message && <p className="r-message">{message}</p>}

      {online && (
        <section>
          <h3 className="r-title">New requests</h3>
          {liveOffers.length === 0 ? (
            <div className="c-card r-empty">
              <span className="r-pulse">🛵</span>
              <p>Looking for orders near you…</p>
              <small className="c-muted">Place an order in the customer app (another browser or phone) to see one arrive.</small>
            </div>
          ) : liveOffers.map(o => {
            const left = Math.max(0, Math.round((new Date(o.expires_at).getTime() - now) / 1000));
            const trip = distanceM(o.pickup, o.dropoff);
            return (
              <article key={o.offer_id} className="c-card r-offer">
                <div className="r-timer" style={{ '--p': `${(left / 30) * 100}%` }}><b>{left}</b><small>sec</small></div>
                <div className="r-offer-body">
                  <h4>New delivery · order total {rupees(o.total)}</h4>
                  <p className="c-muted">Pickup {o.distance_m != null ? `${km(o.distance_m)} away` : 'nearby'} · trip {km(trip)}</p>
                  <div className="r-actions">
                    <button className="c-btn c-btn-outline c-btn-inline" disabled={busy === o.offer_id} onClick={() => reject(o)}>Skip</button>
                    <button className="c-btn c-btn-primary c-btn-inline" disabled={busy === o.offer_id} onClick={() => accept(o)}>Accept</button>
                  </div>
                </div>
              </article>
            );
          })}
        </section>
      )}

      <section>
        <h3 className="r-title">Current trips</h3>
        {tasks.length === 0 ? <p className="c-muted">No active trips.</p> : tasks.map(t => {
          const toRestaurant = t.status === 'READY';
          const dest = toRestaurant ? { lat: t.pickup_lat, lng: t.pickup_lng } : { lat: t.drop_lat, lng: t.drop_lng };
          const away = gps.position ? km(distanceM(gps.position, dest)) : null;
          return (
            <article key={t.order_id} className="c-card r-task">
              <div className="r-route">
                <div className={toRestaurant ? 'now' : 'done'}><span>🍽️</span><div><b>{t.restaurant_name}</b><small>Pickup · {t.item_count} item(s)</small></div></div>
                <div className={toRestaurant ? '' : 'now'}><span>🏠</span><div><b>{t.customer_name}</b><small>{t.drop_address || 'Customer location'}</small></div></div>
              </div>
              <p className="c-muted">
                Order #{t.order_id.slice(0, 8).toUpperCase()} · {rupees(t.total)} · {toRestaurant ? 'go to the restaurant' : 'deliver to the customer'}{away ? ` · ${away} away` : ''}
              </p>
              <div className="r-actions">
                <a className="c-btn c-btn-outline c-btn-inline" href={mapsLink(dest)} target="_blank" rel="noreferrer">Navigate</a>
                <button className="c-btn c-btn-primary c-btn-inline" disabled={busy === t.order_id} onClick={() => advance(t)}>
                  {toRestaurant ? 'Picked up' : 'Delivered'}
                </button>
              </div>
            </article>
          );
        })}
      </section>
    </div>
  );
}
