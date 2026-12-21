import { useState } from 'react';
import { api } from '../api.js';
import OpsView from './OpsView.jsx';
import TrackView from './TrackView.jsx';
import SupportView from './SupportView.jsx';

export default function OpsApp() {
  const [tab, setTab] = useState('ops');
  const [adminToken, setAdminToken] = useState('');
  const [email, setEmail] = useState('admin@tomato.local');
  const [password, setPassword] = useState('');
  const [error, setError] = useState('');

  async function login(e) {
    e.preventDefault();
    setError('');
    try {
      const res = await api('/api/auth/login', { method: 'POST', body: { email, password } });
      if (res.role !== 'admin') throw new Error('That account is not an admin');
      setAdminToken(res.token);
      setPassword('');
    } catch (err) {
      setError(err.message);
    }
  }

  return (
    <div className="app">
      <header>
        <h1>Tomato Live</h1>
        <nav>
          {['ops', 'track', 'support'].map(t => (
            <button key={t} className={tab === t ? 'active' : ''} onClick={() => setTab(t)}>{t}</button>
          ))}
          <a href="/docs" target="_blank" rel="noreferrer">API docs</a>
        </nav>
        {adminToken ? (
          <button onClick={() => setAdminToken('')}>Log out admin</button>
        ) : (
          <form className="inline" onSubmit={login}>
            <input value={email} onChange={e => setEmail(e.target.value)} placeholder="admin email" />
            <input type="password" value={password} onChange={e => setPassword(e.target.value)} placeholder="password" />
            <button>Admin login</button>
          </form>
        )}
      </header>
      {error && <p className="error">{error}</p>}
      <main>
        {tab === 'ops' && <OpsView adminToken={adminToken} />}
        {tab === 'track' && <TrackView />}
        {tab === 'support' && <SupportView />}
      </main>
    </div>
  );
}
