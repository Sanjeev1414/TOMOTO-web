import { useEffect, useRef, useState } from 'react';
import { api } from '../api.js';
import MapView from '../MapView.jsx';

// Customer view: subscribes to GET /api/orders/{id}/track (Server-Sent Events).
// EventSource cannot send headers, so the token goes in ?access_token= (the backend allows this for GET only).
export default function TrackView() {
  const [orderId, setOrderId] = useState('');
  const [token, setToken] = useState('');
  const [order, setOrder] = useState(null);
  const [last, setLast] = useState(null);
  const [log, setLog] = useState([]);
  const [error, setError] = useState('');
  const source = useRef(null);

  useEffect(() => () => source.current?.close(), []);

  async function start(e) {
    e.preventDefault();
    source.current?.close();
    setError('');
    setLog([]);
    try {
      setOrder(await api(`/api/orders/${orderId}`, { token }));
    } catch (err) {
      setError(err.message);
      return;
    }
    const es = new EventSource(`/api/orders/${orderId}/track?access_token=${encodeURIComponent(token)}`);
    const onEvent = ev => {
      const data = JSON.parse(ev.data);
      if (ev.type !== 'heartbeat') setLast(data);
      setLog(l => [`${new Date().toLocaleTimeString()} ${ev.type} ${data.status ?? ''} eta=${data.eta_seconds ?? '-'}s`, ...l].slice(0, 30));
    };
    ['snapshot', 'status', 'location', 'rider_assigned', 'heartbeat'].forEach(t => es.addEventListener(t, onEvent));
    es.onerror = () => setError('stream closed (order finished, or connection lost)');
    source.current = es;
  }

  const riders = last?.rider_location ? [{ rider_id: last.rider_id, ...last.rider_location }] : [];
  const orders = order ? [{
    id: order.id, status: last?.status || order.status,
    pickup_lat: order.pickup.lat, pickup_lng: order.pickup.lng, drop_lat: order.dropoff.lat, drop_lng: order.dropoff.lng,
  }] : [];

  return (
    <div>
      <form className="inline" onSubmit={start}>
        <input placeholder="order id" value={orderId} onChange={e => setOrderId(e.target.value.trim())} required />
        <input placeholder="customer token" value={token} onChange={e => setToken(e.target.value.trim())} required />
        <button>Track live</button>
      </form>
      {error && <p className="error">{error}</p>}
      {last && (
        <div className="status">
          <b>{last.status}</b>
          {last.eta_seconds != null && <span> - about {Math.max(1, Math.round(last.eta_seconds / 60))} min ({last.eta_phase})</span>}
          <small> {last.eta_note}</small>
        </div>
      )}
      {order && <MapView riders={riders} orders={orders} highlightRider={last?.rider_id}
                         center={[order.pickup.lat, order.pickup.lng]} />}
      <pre className="log">{log.join('\n')}</pre>
    </div>
  );
}
