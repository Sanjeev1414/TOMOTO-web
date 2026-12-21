import { useEffect, useRef } from 'react';
import L from 'leaflet';

// A Leaflet map drawing riders (green dots) and orders (restaurant -> customer lines).
// Markers are redrawn on every update; at <= 500 items this is cheap.
export default function MapView({ riders = [], orders = [], highlightRider, center = [12.9716, 77.5946], onOrderClick }) {
  const box = useRef(null);
  const map = useRef(null);
  const layer = useRef(null);

  useEffect(() => {
    map.current = L.map(box.current).setView(center, 13);
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
      maxZoom: 19,
      attribution: '&copy; OpenStreetMap contributors',
    }).addTo(map.current);
    layer.current = L.layerGroup().addTo(map.current);
    return () => map.current.remove();
  }, []);

  useEffect(() => {
    const group = layer.current;
    if (!group) return;
    group.clearLayers();
    orders.forEach(o => {
      const colour = o.status === 'PICKED_UP' ? '#2563eb' : o.status === 'READY' ? '#f59e0b' : '#9ca3af';
      L.polyline([[o.pickup_lat, o.pickup_lng], [o.drop_lat, o.drop_lng]], { color: colour, weight: 2, opacity: 0.7 })
        .on('click', () => onOrderClick?.(o.id))
        .bindTooltip(`${o.status} ${o.id.slice(0, 8)}`)
        .addTo(group);
      L.circleMarker([o.pickup_lat, o.pickup_lng], { radius: 4, color: '#dc2626' }).addTo(group);
    });
    riders.forEach(r => {
      const mine = r.rider_id === highlightRider;
      L.circleMarker([r.lat, r.lng], {
        radius: mine ? 9 : 5, color: mine ? '#7c3aed' : '#16a34a', fillOpacity: 0.8,
      }).bindTooltip(`rider ${String(r.rider_id).slice(0, 8)}`).addTo(group);
    });
  }, [riders, orders, highlightRider]);

  return <div ref={box} className="map" />;
}
