import { useState } from 'react';
import LoginPage from './LoginPage.jsx';
import HomePage from './HomePage.jsx';
import RestaurantPage from './RestaurantPage.jsx';
import ProfilePage from './ProfilePage.jsx';
import ProfileSetup from './ProfileSetup.jsx';
import { BottomNav, EmptyState, Footer, Header, MiniHeader, Sidebar } from './Layout.jsx';
import { clearSession, loadSession, saveSession, updateSessionProfile } from './session.js';
import { match, navigate, usePath } from './router.js';

// The customer food app.
// 1. not logged in -> login (phone + OTP)   2. profile incomplete -> profile setup   3. the app
// Layout: header on top + sidebar (desktop; icons only on tablets), bottom tab bar on phones, footer at the end.
export default function CustomerApp() {
  const [session, setSession] = useState(loadSession);
  const [search, setSearch] = useState('');
  const path = usePath();

  if (!session) {
    return <LoginPage onLogin={login => { setSession(saveSession(login)); navigate('/'); }} />;
  }
  function logout() {
    clearSession();
    setSession(null);
    navigate('/login');
  }

  if (!session.profileComplete) {
    return (
      <div className="c-app">
        <MiniHeader onLogout={logout} />
        <ProfileSetup token={session.token} initial={{ name: session.user.name }}
                      onSaved={profile => { setSession(updateSessionProfile(session, profile)); navigate('/'); }} />
      </div>
    );
  }

  const onProfileSaved = profile => setSession(updateSessionProfile(session, profile));
  return (
    <div className="c-app">
      <Header user={session.user} address={session.address} search={search} onSearch={setSearch} onLogout={logout} />
      <div className="c-shell">
        <Sidebar path={path} onLogout={logout} />
        <main className="c-main">
          <Page path={path} session={session} search={search} onLogout={logout} onProfileSaved={onProfileSaved} />
          <Footer />
        </main>
      </div>
      <BottomNav path={path} />
    </div>
  );
}

function Page({ path, session, search, onLogout, onProfileSaved }) {
  const restaurant = match('/r/:id', path);
  if (restaurant) return <RestaurantPage id={restaurant.id} address={session.address} />;
  if (path === '/profile') return <ProfilePage token={session.token} onLogout={onLogout} onSaved={onProfileSaved} />;
  if (path === '/offers') return <EmptyState icon="🏷️" title="Offers are on the way" text="Coupons like WELCOME50 and FLAT75 arrive with the cart." />;
  if (path === '/cart') return <EmptyState icon="🛒" title="Your cart is empty" text="Add something tasty from a restaurant."
                                           action={<button className="c-btn c-btn-primary c-btn-inline" onClick={() => navigate('/')}>Browse restaurants</button>} />;
  if (path === '/orders') return <EmptyState icon="📦" title="No orders yet" text="Your orders and live tracking will show up here." />;
  if (path === '/help') return <EmptyState icon="💬" title="Help & support" text="Ask 'where is my order?' once you have an order." />;
  return <HomePage address={session.address} search={search} />;
}
