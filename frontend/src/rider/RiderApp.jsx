import { useEffect, useRef, useState } from 'react';
import { api } from '../api.js';
import RiderHome from './RiderHome.jsx';
import RiderSetup from './RiderSetup.jsx';

// The delivery-partner app (same login page, "Deliver & earn" tab).
// 1. load my profile   2. not onboarded -> vehicle form   3. home: online switch, offers, trips
export default function RiderApp({ session, onLogout }) {
  const [profile, setProfile] = useState(null);
  const [error, setError] = useState('');
  const logout = useRef(onLogout);
  logout.current = onLogout;

  useEffect(() => {
    api('/api/rider/me', { token: session.token })
      .then(setProfile)
      .catch(e => (e.status === 401 ? logout.current() : setError(e.message)));
  }, [session.token]);

  return (
    <div className="c-app r-app">
      <header className="c-header r-header">
        <span className="c-logo"><span>🍅</span> Tomato <small className="c-partner-tag">PARTNER</small></span>
        {profile?.onboarded && <span className="r-hello">Hi, {profile.name.split(' ')[0]}</span>}
        <button className="c-link c-push-right" onClick={onLogout}>Logout</button>
      </header>
      <main className="r-main">
        {error && <p className="c-error">{error}</p>}
        {!profile && !error && <p className="c-muted r-loading">Loading…</p>}
        {profile && !profile.onboarded && (
          <RiderSetup token={session.token} initialName={profile.name} onDone={setProfile} />
        )}
        {profile?.onboarded && <RiderHome token={session.token} profile={profile} onProfile={setProfile} />}
      </main>
    </div>
  );
}
