import { useEffect, useRef, useState } from 'react';
import { api } from '../api.js';

// While the rider is online, send the position every 5 seconds (the brief's ping rate).
// Real GPS is used when the phone is inside the Bengaluru service area. Otherwise (testing from another
// city, or location permission denied) a demo GPS starts at the work area and drives towards the current
// pickup or drop point, so the customer still sees the rider move on the map.
const PING_MS = 5000;
const DEMO_STEP_M = 90;          // demo GPS distance per ping
const CITY = { lat: 12.9716, lng: 77.5946 };
const SERVICE_RADIUS_M = 30000;

export function distanceM(a, b) {
  const R = 6371000;
  const rad = d => (d * Math.PI) / 180;
  const dLat = rad(b.lat - a.lat);
  const dLng = rad(b.lng - a.lng);
  const h = Math.sin(dLat / 2) ** 2 + Math.cos(rad(a.lat)) * Math.cos(rad(b.lat)) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.sqrt(h));
}

function stepTowards(from, to, meters) {
  const d = distanceM(from, to);
  if (d <= meters) return { ...to };
  const f = meters / d;
  return { lat: from.lat + (to.lat - from.lat) * f, lng: from.lng + (to.lng - from.lng) * f };
}

/** target(): where the demo GPS should drive now (pickup or drop), or null to stay put. */
export function useLocationPings({ online, riderId, token, home, target }) {
  const [position, setPosition] = useState(null);
  const [source, setSource] = useState('demo');
  const [error, setError] = useState('');
  const pos = useRef(null);
  const gps = useRef(null);
  const targetRef = useRef(target);
  targetRef.current = target;

  // Real GPS, if the browser allows it and the rider is in the city.
  useEffect(() => {
    if (!online || !navigator.geolocation) return undefined;
    const id = navigator.geolocation.watchPosition(
      p => {
        const here = { lat: p.coords.latitude, lng: p.coords.longitude };
        gps.current = distanceM(here, CITY) <= SERVICE_RADIUS_M ? here : null;
      },
      () => { gps.current = null; },
      { enableHighAccuracy: true, maximumAge: 5000, timeout: 10000 },
    );
    return () => navigator.geolocation.clearWatch(id);
  }, [online]);

  useEffect(() => {
    if (!online || !riderId || !home) return undefined;
    if (!pos.current) pos.current = { ...home };
    let stopped = false;

    async function ping() {
      let next;
      if (gps.current) {
        next = gps.current;
        setSource('gps');
      } else {
        const t = targetRef.current?.();
        next = t ? stepTowards(pos.current, t, DEMO_STEP_M) : pos.current;
        setSource('demo');
      }
      pos.current = next;
      try {
        await api(`/api/riders/${riderId}/location`, { token, method: 'POST', body: next });
        if (!stopped) { setPosition(next); setError(''); }
      } catch (e) {
        if (!stopped) setError(e.message);
      }
    }

    ping();
    const timer = setInterval(ping, PING_MS);
    return () => { stopped = true; clearInterval(timer); };
  }, [online, riderId, token, home]);

  return { position, source, error };
}
