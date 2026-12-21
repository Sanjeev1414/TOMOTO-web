import { useEffect, useRef, useState } from 'react';
import L from 'leaflet';
import { api } from '../api.js';

const dot = (cls, emoji) => L.divIcon({ className: `a-dot ${cls}`, html: `<span>${emoji}</span>`, iconSize: [28, 28], iconAnchor: [14, 14] });

// Riders (🛵 busy = green, idle = grey) and open orders (restaurant -> customer lines), refreshed every 3 s.
export default function LiveMapTab({ token }) {
  const box = useRef(null);
  const map = useRef(null);
  const layer = useRef(null);
  const [counts, setCounts] = useState({ riders: 0, orders: 0 });
  const [error, setError] = useState('');

  useEffect(() => {
    map.current = L.map(box.current).setView([12.9716, 77.6212], 13);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '&copy; OpenStreetMap' }).addTo(map.current);
    layer.current = L.layerGroup().addTo(map.current);
    return () => map.current.remove();
  }, []);

  useEffect(() => {
    let alive = true;
    async function load() {
      try {
        const m = await api('/api/ops/map', { token });
        if (!alive) return;
        const busy = new Set(m.orders.filter(o => o.rider_id).map(o => o.rider_id));
        layer.current.clearLayers();
        m.orders.forEach(o => {
          const colour = o.status === 'PICKED_UP' ? '#1e9e62' : o.status === 'READY' ? '#f5a524' : '#9aa0ab';
          L.polyline([[o.pickup_lat, o.pickup_lng], [o.drop_lat, o.drop_lng]], { color: colour, weight: 3, opacity: 0.8 })
            .bindTooltip(`#${o.id.slice(0, 8).toUpperCase()} · ${o.status.toLowerCase()}`).addTo(layer.current);
          L.marker([o.pickup_lat, o.pickup_lng], { icon: dot('rest', '🍳') }).addTo(layer.current);
          L.marker([o.drop_lat, o.drop_lng], { icon: dot('home', '🏠') }).addTo(layer.current);
        });
        m.riders.forEach(r => {
          L.marker([r.lat, r.lng], { icon: dot(busy.has(r.rider_id) ? 'busy' : 'idle', '🛵') })
            .bindTooltip(`rider ${String(r.rider_id).slice(0, 8)} · ${busy.has(r.rider_id) ? 'on a delivery' : 'available'}`).addTo(layer.current);
        });
        setCounts({ riders: m.riders.length, orders: m.orders.length });
        setError('');
      } catch (e) {
        if (alive) setError(e.message);
      }
    }
    load();
    const t = setInterval(load, 3000);
    return () => { alive = false; clearInterval(t); };
  }, [token]);

  return (
    <div>
      <div className="a-map-legend">
        <span><i className="busy" /> rider on a delivery</span>
        <span><i className="idle" /> rider available</span>
        <span><i className="line-ready" /> ready / waiting</span>
        <span><i className="line-go" /> on the way</span>
        <b>{counts.riders} riders online · {counts.orders} open orders</b>
      </div>
      {error && <p className="a-error">{error}</p>}
      <div ref={box} className="a-map" />
    </div>
  );
}
