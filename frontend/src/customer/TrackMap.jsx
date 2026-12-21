import { useEffect, useRef } from 'react';
import L from 'leaflet';

const icon = (emoji, cls = '') => L.divIcon({ className: `c-pin ${cls}`, html: `<span>${emoji}</span>`, iconSize: [40, 40], iconAnchor: [20, 20] });

// Restaurant 🍳, home 🏠 and the rider 🛵 (moves on every location event).
export default function TrackMap({ pickup, drop, rider }) {
  const box = useRef(null);
  const map = useRef(null);
  const riderMarker = useRef(null);

  useEffect(() => {
    map.current = L.map(box.current, { zoomControl: false, attributionControl: true });
    L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', { maxZoom: 19, attribution: '&copy; OpenStreetMap' }).addTo(map.current);
    L.marker([pickup.lat, pickup.lng], { icon: icon('🍳') }).addTo(map.current);
    L.marker([drop.lat, drop.lng], { icon: icon('🏠') }).addTo(map.current);
    L.polyline([[pickup.lat, pickup.lng], [drop.lat, drop.lng]], { color: '#e23d3d', weight: 3, dashArray: '6 8', opacity: 0.6 }).addTo(map.current);
    map.current.fitBounds([[pickup.lat, pickup.lng], [drop.lat, drop.lng]], { padding: [50, 50] });
    return () => map.current.remove();
  }, [pickup.lat, pickup.lng, drop.lat, drop.lng]);

  useEffect(() => {
    if (!map.current || !rider) return;
    if (!riderMarker.current) {
      riderMarker.current = L.marker([rider.lat, rider.lng], { icon: icon('🛵', 'rider') }).addTo(map.current);
    } else {
      riderMarker.current.setLatLng([rider.lat, rider.lng]);
    }
  }, [rider?.lat, rider?.lng]);

  return <div ref={box} className="c-track-map" />;
}
