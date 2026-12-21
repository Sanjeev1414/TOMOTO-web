import { useEffect, useState } from 'react';
import { api } from '../api.js';
import { navigate, usePath } from '../customer/router.js';
import Overview from './Overview.jsx';
import OrdersTab from './OrdersTab.jsx';
import LiveMapTab from './LiveMapTab.jsx';
import { CustomersTab, PaymentsTab, RestaurantsTab, RidersTab } from './Tables.jsx';

const KEY = 'tomato.admin';
const TABS = [
  ['overview', '📊', 'Overview'], ['map', '🗺️', 'Live map'], ['orders', '📦', 'Orders'], ['riders', '🛵', 'Riders'],
  ['restaurants', '🍳', 'Restaurants'], ['customers', '👥', 'Customers'], ['payments', '💳', 'Payments'],
];

// Admin session lives in sessionStorage: closing the tab logs the admin out.
function loadAdmin() {
  try {
    const s = JSON.parse(sessionStorage.getItem(KEY) || 'null');
    return s && s.expiresAt > Date.now() ? s : null;
  } catch {
    return null;
  }
}

export default function AdminApp() {
  const [admin, setAdmin] = useState(loadAdmin);
  const [includeTest, setIncludeTest] = useState(false);
  const path = usePath();
  const tab = path.split('/')[2] || 'overview';

  useEffect(() => { document.title = 'Tomato Admin'; }, []);

  if (!admin) return <AdminLogin onLogin={setAdmin} />;

  function logout() {
    try { sessionStorage.removeItem(KEY); } catch { /* ignore */ }
    setAdmin(null);
  }

  const props = { token: admin.token, includeTest };
  return (
    <div className="a-app">
      <aside className="a-side">
        <div className="a-brand">🍅 Tomato <span>Admin</span></div>
        <nav>
          {TABS.map(([id, icon, label]) => (
            <button key={id} className={tab === id ? 'on' : ''} onClick={() => navigate(`/admin/${id}`)}>
              <span>{icon}</span>{label}
            </button>
          ))}
        </nav>
        <div className="a-side-foot">
          <small>{admin.email}</small>
          <button onClick={logout}>↩ Log out</button>
        </div>
      </aside>
      <main className="a-main">
        <header className="a-top">
          <h1>{TABS.find(t => t[0] === tab)?.[2] || 'Overview'}</h1>
          <label className="a-toggle" title="Show actors created by the graders' /api/eval/actors calls">
            <input type="checkbox" checked={includeTest} onChange={e => setIncludeTest(e.target.checked)} /> Include test data
          </label>
          <a className="a-link" href="/" target="_blank" rel="noreferrer">Customer app ↗</a>
          <a className="a-link" href="/docs" target="_blank" rel="noreferrer">API docs ↗</a>
        </header>
        {tab === 'overview' && <Overview {...props} />}
        {tab === 'map' && <LiveMapTab {...props} />}
        {tab === 'orders' && <OrdersTab {...props} />}
        {tab === 'riders' && <RidersTab {...props} />}
        {tab === 'restaurants' && <RestaurantsTab {...props} />}
        {tab === 'customers' && <CustomersTab {...props} />}
        {tab === 'payments' && <PaymentsTab {...props} />}
      </main>
    </div>
  );
}

function AdminLogin({ onLogin }) {
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function submit(e) {
    e.preventDefault();
    setBusy(true);
    setError('');
    try {
      const res = await api('/api/auth/login', { method: 'POST', body: { email, password } });
      if (res.role !== 'admin') throw new Error('This account is not an admin');
      const session = { token: res.token, email, expiresAt: Date.now() + res.expires_in_seconds * 1000 };
      try { sessionStorage.setItem(KEY, JSON.stringify(session)); } catch { /* ignore */ }
      setPassword('');
      onLogin(session);
      if (!window.location.pathname.startsWith('/admin/')) navigate('/admin/overview');
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="a-login">
      <form className="a-login-card" onSubmit={submit}>
        <div className="a-brand dark">🍅 Tomato <span>Admin</span></div>
        <h2>Sign in to the control room</h2>
        <p>Live orders, riders, payments and dispatch decisions.</p>
        <label htmlFor="a-email">Email</label>
        <input id="a-email" type="email" autoComplete="username" value={email} onChange={e => setEmail(e.target.value)} required />
        <label htmlFor="a-pass">Password</label>
        <input id="a-pass" type="password" autoComplete="current-password" value={password} onChange={e => setPassword(e.target.value)} required />
        {error && <p className="a-error">{error}</p>}
        <button disabled={busy}>{busy ? 'Signing in…' : 'Sign in'}</button>
        <small>Admins only. Customers use the app at <a href="/">/</a>.</small>
      </form>
    </div>
  );
}
