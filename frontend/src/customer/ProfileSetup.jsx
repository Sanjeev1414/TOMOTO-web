import { useEffect, useState } from 'react';
import { api } from '../api.js';

const LABELS = [['Home', '🏠'], ['Work', '💼'], ['Other', '📍']];
const PREFS = [['VEG', '🥦', 'Veg'], ['NON_VEG', '🍗', 'Non-veg'], ['ANY', '🍽️', 'Anything']];

// Shown after OTP when the profile is not complete, and reused for "Edit profile".
export default function ProfileSetup({ token, initial, onSaved, onCancel }) {
  const [areas, setAreas] = useState([]);
  const [name, setName] = useState(initial?.name && initial.name !== 'Tomato Foodie' ? initial.name : '');
  const [email, setEmail] = useState(initial?.email || '');
  const [area, setArea] = useState(initial?.address?.area || '');
  const [line, setLine] = useState(initial?.address?.line || '');
  const [label, setLabel] = useState(initial?.address?.label || 'Home');
  const [pref, setPref] = useState(initial?.food_pref || 'ANY');
  const [gps, setGps] = useState(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    api('/api/areas').then(r => setAreas(r.areas)).catch(e => setError(e.message));
  }, []);

  function useMyLocation() {
    if (!navigator.geolocation) return setError('Location is not available in this browser');
    navigator.geolocation.getCurrentPosition(
      p => setGps({ lat: p.coords.latitude, lng: p.coords.longitude }),
      () => setError('Could not read your location; please pick an area'),
      { timeout: 8000 },
    );
  }

  async function save(e) {
    e.preventDefault();
    setError('');
    setBusy(true);
    try {
      const profile = await api('/api/me/profile', {
        token, method: 'PUT',
        body: { name, email: email || undefined, food_pref: pref, address: { label, line, area, ...(gps || {}) } },
      });
      onSaved(profile);
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  const ready = name.trim().length >= 2 && area && line.trim().length >= 5;
  return (
    <div className="c-setup">
      <form className="c-card c-setup-card c-rise" onSubmit={save}>
        <div className="c-setup-head">
          <span className="c-setup-emoji">👋</span>
          <div>
            <h2>{onCancel ? 'Edit your profile' : 'Complete your profile'}</h2>
            <p className="c-muted">So we know who you are and where to deliver.</p>
          </div>
        </div>

        <div className="c-two">
          <div>
            <label className="c-label" htmlFor="pname">Full name *</label>
            <input id="pname" className="c-input" value={name} maxLength={60} placeholder="e.g. Asha Rao"
                   onChange={e => setName(e.target.value)} autoFocus />
          </div>
          <div>
            <label className="c-label" htmlFor="pemail">Email <span className="c-muted">(optional)</span></label>
            <input id="pemail" className="c-input" type="email" value={email} maxLength={200} placeholder="you@example.com"
                   onChange={e => setEmail(e.target.value)} />
          </div>
        </div>

        <label className="c-label">Delivery area *</label>
        <div className="c-chips wrap">
          {areas.map(a => (
            <button type="button" key={a.name} className={`c-chip ${area === a.name ? 'on' : ''}`} onClick={() => setArea(a.name)}>
              {a.name}
            </button>
          ))}
        </div>
        <button type="button" className="c-link c-gps" onClick={useMyLocation}>
          {gps ? `📍 Using your location (${gps.lat.toFixed(4)}, ${gps.lng.toFixed(4)})` : '📍 Use my current location for a precise pin'}
        </button>

        <label className="c-label" htmlFor="pline">House / flat, street, landmark *</label>
        <input id="pline" className="c-input" value={line} maxLength={200} placeholder="Flat 4B, 12th Main Road, near the park"
               onChange={e => setLine(e.target.value)} />

        <label className="c-label">Save address as</label>
        <div className="c-segment">
          {LABELS.map(([value, icon]) => (
            <button type="button" key={value} className={label === value ? 'on' : ''} onClick={() => setLabel(value)}>{icon} {value}</button>
          ))}
        </div>

        <label className="c-label">Food preference</label>
        <div className="c-segment">
          {PREFS.map(([value, icon, text]) => (
            <button type="button" key={value} className={pref === value ? 'on' : ''} onClick={() => setPref(value)}>{icon} {text}</button>
          ))}
        </div>

        {error && <p className="c-error">{error}</p>}
        <button className="c-btn c-btn-primary" disabled={!ready || busy}>{busy ? 'Saving…' : 'Save and continue'}</button>
        {onCancel && <button type="button" className="c-btn c-btn-outline" onClick={onCancel}>Cancel</button>}
      </form>
    </div>
  );
}
