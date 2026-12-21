import { useEffect, useState } from 'react';
import { api } from '../api.js';
import ProfileSetup from './ProfileSetup.jsx';

const PREF_TEXT = { VEG: '🥦 Veg', NON_VEG: '🍗 Non-veg', ANY: '🍽️ Anything' };

// Profile from GET /api/me (the server's copy), with an edit form.
export default function ProfilePage({ token, onLogout, onSaved }) {
  const [me, setMe] = useState(null);
  const [editing, setEditing] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    api('/api/me', { token }).then(setMe).catch(e => setError(e.message));
  }, [token]);

  if (editing && me) {
    return <ProfileSetup token={token} initial={me} onCancel={() => setEditing(false)}
                         onSaved={p => { setMe(p); setEditing(false); onSaved(p); }} />;
  }

  return (
    <div className="c-page c-narrow">
      <h1 className="c-title">Profile</h1>
      {error && <p className="c-error">{error}</p>}
      {me && (
        <>
          <div className="c-card c-profile-card c-rise">
            <div className="c-avatar big">{me.name.charAt(0).toUpperCase()}</div>
            <div>
              <h2>{me.name}</h2>
              <p className="c-muted">{me.phone}{me.email ? ` · ${me.email}` : ''}</p>
              <span className="c-tag">{me.role}</span>
            </div>
            <button className="c-link c-push-right" onClick={() => setEditing(true)}>Edit</button>
          </div>
          <div className="c-card c-list c-rise">
            <div><span>📍</span> {me.address?.label || 'Address'} <b>{me.address ? `${me.address.line}, ${me.address.area}` : 'Not set'}</b></div>
            <div><span>🍽️</span> Food preference <b>{PREF_TEXT[me.food_pref] || 'Anything'}</b></div>
            <div><span>💳</span> Payment <b>Mock provider (demo)</b></div>
            <div><span>🔒</span> Login <b>Phone + OTP</b></div>
          </div>
        </>
      )}
      <button className="c-btn c-btn-outline" onClick={onLogout}>Logout</button>
    </div>
  );
}
