import { useEffect, useState } from 'react';
import { api } from '../api.js';

const VEHICLES = [
  ['bike', '🏍️', 'Bike', 'Up to 2 orders'],
  ['scooter', '🛵', 'Scooter', 'Up to 2 orders'],
  ['ev', '⚡', 'Electric', 'Up to 2 orders'],
  ['cycle', '🚲', 'Cycle', '1 order, no licence'],
];

// The delivery-partner form after the first OTP login: name, vehicle, papers, work area.
// The server checks every field again and decides the capacity; this page only helps typing.
export default function RiderSetup({ token, initialName, onDone }) {
  const [areas, setAreas] = useState([]);
  const [form, setForm] = useState({ name: initialName === 'Tomato Partner' ? '' : initialName || '',
    vehicle_type: 'bike', vehicle_number: '', licence_number: '', work_area: 'Indiranagar' });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const cycle = form.vehicle_type === 'cycle';
  const set = (k, v) => setForm(f => ({ ...f, [k]: v }));

  useEffect(() => {
    api('/api/areas').then(r => setAreas(r.areas)).catch(e => setError(e.message));
  }, []);

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      const body = cycle ? { name: form.name, vehicle_type: 'cycle', work_area: form.work_area } : form;
      onDone(await api('/api/rider/onboarding', { token, method: 'POST', body }));
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  const ready = form.name.trim() && (cycle || (form.vehicle_number.trim() && form.licence_number.trim()));
  return (
    <div className="r-setup">
      <form className="c-card r-setup-card" onSubmit={submit}>
        <div className="r-steps"><span className="done">Mobile verified</span><span className="now">Vehicle details</span><span>Start delivering</span></div>
        <h2>Become a delivery partner</h2>
        <p className="c-muted">Takes a minute. Your licence number is stored securely and only the last 4 digits are ever shown.</p>

        <label className="c-label" htmlFor="r-name">Full name (as on your licence)</label>
        <input id="r-name" className="c-input" value={form.name} maxLength={100} onChange={e => set('name', e.target.value)} autoFocus />

        <span className="c-label">Your vehicle</span>
        <div className="r-vehicles">
          {VEHICLES.map(([key, icon, label, note]) => (
            <button type="button" key={key} className={form.vehicle_type === key ? 'active' : ''} onClick={() => set('vehicle_type', key)}>
              <span className="r-veh-icon">{icon}</span><b>{label}</b><small>{note}</small>
            </button>
          ))}
        </div>

        {!cycle && (
          <div className="r-two">
            <div>
              <label className="c-label" htmlFor="r-number">Vehicle number</label>
              <input id="r-number" className="c-input r-upper" placeholder="KA 01 AB 1234" maxLength={13}
                     value={form.vehicle_number} onChange={e => set('vehicle_number', e.target.value)} />
            </div>
            <div>
              <label className="c-label" htmlFor="r-licence">Driving licence number</label>
              <input id="r-licence" className="c-input r-upper" placeholder="KA01 2019 0001234" maxLength={20}
                     value={form.licence_number} onChange={e => set('licence_number', e.target.value)} />
            </div>
          </div>
        )}

        <label className="c-label" htmlFor="r-area">Preferred work area</label>
        <select id="r-area" className="c-input" value={form.work_area} onChange={e => set('work_area', e.target.value)}>
          {areas.map(a => <option key={a.name} value={a.name}>{a.name}</option>)}
        </select>
        <p className="c-fine">Most demo restaurants are around Indiranagar and Domlur, so you get orders fastest there.</p>

        {error && <p className="c-error">{error}</p>}
        <button className="c-btn c-btn-primary" disabled={busy || !ready}>{busy ? 'Saving…' : 'Submit and start'}</button>
      </form>
    </div>
  );
}
