import { useEffect, useRef, useState } from 'react';
import { navigate } from './router.js';

/** Navigation entries shared by the desktop sidebar and the mobile bottom tab bar. */
export const NAV = [
  { path: '/', label: 'Home', icon: '🏠' },
  { path: '/offers', label: 'Offers', icon: '🏷️' },
  { path: '/cart', label: 'Cart', icon: '🛒' },
  { path: '/orders', label: 'My orders', icon: '📦' },
  { path: '/help', label: 'Help & support', icon: '💬' },
  { path: '/profile', label: 'Profile', icon: '👤' },
];

const isActive = (item, path) => (item.path === '/' ? path === '/' || path.startsWith('/r/') : path.startsWith(item.path));

export function Header({ user, address, search, onSearch, cartCount = 0, onLogout }) {
  const [open, setOpen] = useState(false);
  const menu = useRef(null);
  useEffect(() => {
    const close = e => { if (menu.current && !menu.current.contains(e.target)) setOpen(false); };
    document.addEventListener('click', close);
    return () => document.removeEventListener('click', close);
  }, []);

  return (
    <header className="c-header">
      <button className="c-logo" onClick={() => navigate('/')}><span>🍅</span> Tomato</button>
      <div className="c-location" title="Delivery address" onClick={() => navigate('/profile')}>
        <span>📍</span>
        <div><b>{address?.label || 'Deliver to'}</b><small>{address ? `${address.area}, Bengaluru` : 'Bengaluru'}</small></div>
      </div>
      <label className="c-search">
        <span>🔍</span>
        <input placeholder="Search restaurants or cuisines" value={search}
               onChange={e => { onSearch(e.target.value); navigate('/'); }} />
      </label>
      <nav className="c-top-nav">
        <button onClick={() => navigate('/offers')}>🏷️ <span>Offers</span></button>
        <button onClick={() => navigate('/help')}>💬 <span>Help</span></button>
        <button className="c-cart-btn" onClick={() => navigate('/cart')} aria-label="Cart">
          🛒 <span>Cart</span>
          {cartCount > 0 && <span className="c-badge">{cartCount}</span>}
        </button>
      </nav>
      <div className="c-profile" ref={menu}>
        <button className="c-avatar" onClick={() => setOpen(o => !o)} aria-label="Account menu">
          {user.name.charAt(0).toUpperCase()}
        </button>
        {open && (
          <div className="c-menu c-rise">
            <div className="c-menu-head">
              <b>{user.name}</b>
              <small>{user.phone}</small>
            </div>
            <button onClick={() => { setOpen(false); navigate('/profile'); }}>👤 Profile</button>
            <button onClick={() => { setOpen(false); navigate('/orders'); }}>📦 My orders</button>
            <button onClick={onLogout}>↩ Logout</button>
          </div>
        )}
      </div>
    </header>
  );
}

/** Phones: a fixed bottom tab bar with the 5 main destinations (desktop uses the top navigation). */
export function BottomNav({ path, cartCount = 0 }) {
  const tabs = NAV.filter(n => n.path !== '/help');
  return (
    <nav className="c-bottom-nav">
      {tabs.map(item => (
        <button key={item.path} className={isActive(item, path) ? 'on' : ''} onClick={() => navigate(item.path)}>
          <span className="c-nav-icon">{item.icon}
            {item.path === '/cart' && cartCount > 0 && <span className="c-badge">{cartCount}</span>}
          </span>
          <small>{item.label.replace('My orders', 'Orders')}</small>
        </button>
      ))}
    </nav>
  );
}

export function Footer() {
  return (
    <footer className="c-footer">
      <div className="c-footer-grid">
        <div>
          <div className="c-logo"><span>🍅</span> Tomato</div>
          <p>Food from Bengaluru's favourite kitchens, with live rider tracking and honest ETAs.</p>
        </div>
        <div>
          <h4>Explore</h4>
          <button onClick={() => navigate('/')}>Restaurants</button>
          <button onClick={() => navigate('/offers')}>Offers</button>
          <button onClick={() => navigate('/orders')}>My orders</button>
        </div>
        <div>
          <h4>Help</h4>
          <button onClick={() => navigate('/help')}>Where is my order?</button>
          <button onClick={() => navigate('/help')}>Why is it late?</button>
          <a href="/docs" target="_blank" rel="noreferrer">API docs</a>
        </div>
        <div>
          <h4>How it works</h4>
          <p className="c-footer-small">Nearest free rider gets an offer in milliseconds · 30 s to accept · live location every 5 s.</p>
        </div>
      </div>
      <div className="c-footer-bottom">
        <span>© 2026 Tomato Live · demo project</span>
        <span>Made in Bengaluru 🇮🇳</span>
      </div>
    </footer>
  );
}

/** Friendly empty state used by pages that have nothing to show yet. */
export function EmptyState({ icon, title, text, action }) {
  return (
    <div className="c-empty c-rise">
      <div className="c-empty-icon">{icon}</div>
      <h2>{title}</h2>
      <p className="c-muted">{text}</p>
      {action}
    </div>
  );
}
