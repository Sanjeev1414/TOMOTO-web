import { useState } from 'react';
import LoginPage from './LoginPage.jsx';
import HomePage from './HomePage.jsx';
import RestaurantPage from './RestaurantPage.jsx';
import ProfilePage from './ProfilePage.jsx';
import ProfileSetup from './ProfileSetup.jsx';
import CartPage from './CartPage.jsx';
import OrderPage from './OrderPage.jsx';
import OrdersPage from './OrdersPage.jsx';
import OffersPage from './OffersPage.jsx';
import HelpPage from './HelpPage.jsx';
import RiderApp from '../rider/RiderApp.jsx';
import { QtyControl, ReplaceCartDialog, ViewCartBar } from './CartWidgets.jsx';
import { BottomNav, Footer, Header, MiniHeader, Sidebar } from './Layout.jsx';
import { useCart } from './useCart.js';
import { clearSession, loadSession, saveSession, updateSessionProfile } from './session.js';
import { match, navigate, usePath } from './router.js';

// The customer food app.
// 1. not logged in -> login (phone + OTP)   2. profile incomplete -> profile setup   3. the app
// Layout: header on top + sidebar (desktop; icons only on tablets), bottom tab bar on phones, footer at the end.
export default function CustomerApp() {
  const [session, setSession] = useState(loadSession);
  const [search, setSearch] = useState('');
  const path = usePath();
  const isRider = session?.user?.role === 'rider';
  const cartApi = useCart(session?.profileComplete && !isRider ? session.token : null);

  if (!session) {
    return <LoginPage onLogin={login => { setSession(saveSession(login)); navigate('/'); }} />;
  }

  function logout() {
    clearSession();
    setSession(null);
    navigate('/login');
  }

  // Delivery partners logged in through the "Deliver & earn" tab get the rider app.
  if (isRider) return <RiderApp session={session} onLogout={logout} />;

  if (!session.profileComplete) {
    return (
      <div className="c-app">
        <MiniHeader onLogout={logout} />
        <ProfileSetup token={session.token} initial={{ name: session.user.name }}
                      onSaved={profile => { setSession(updateSessionProfile(session, profile)); navigate('/'); }} />
      </div>
    );
  }

  const onProfileSaved = profile => { setSession(updateSessionProfile(session, profile)); cartApi.refresh(); };
  return (
    <div className="c-app">
      <Header user={session.user} address={session.address} search={search} onSearch={setSearch}
              cartCount={cartApi.count} onLogout={logout} />
      <div className="c-shell">
        <Sidebar path={path} cartCount={cartApi.count} onLogout={logout} />
        <main className="c-main">
          <Page path={path} session={session} search={search} cartApi={cartApi} onLogout={logout} onProfileSaved={onProfileSaved} />
          <Footer />
        </main>
      </div>
      <BottomNav path={path} cartCount={cartApi.count} />
      <ReplaceCartDialog cart={cartApi.cart} open={!!cartApi.pendingReplace} onYes={cartApi.confirmReplace} onNo={cartApi.cancelReplace} />
    </div>
  );
}

function Page({ path, session, search, cartApi, onLogout, onProfileSaved }) {
  const token = session.token;
  const restaurant = match('/r/:id', path);
  if (restaurant) {
    return (
      <>
        <RestaurantPage id={restaurant.id} address={session.address}
                        renderItemAction={item => <QtyControl qty={cartApi.quantityOf(item.id)} onChange={q => cartApi.setQty(item, q)} />} />
        <ViewCartBar cart={cartApi.cart} />
      </>
    );
  }
  const order = match('/orders/:id', path);
  if (order) return <OrderPage id={order.id} session={session} />;
  if (path === '/cart') return <CartPage token={token} cartApi={cartApi} />;
  if (path === '/orders') return <OrdersPage token={token} />;
  if (path === '/offers') return <OffersPage token={token} cartApi={cartApi} />;
  if (path === '/help') return <HelpPage token={token} />;
  if (path === '/profile') return <ProfilePage token={token} onLogout={onLogout} onSaved={onProfileSaved} />;
  return <HomePage address={session.address} search={search} />;
}
