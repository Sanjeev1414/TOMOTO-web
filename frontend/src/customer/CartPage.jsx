import { useEffect, useRef, useState } from 'react';
import { api } from '../api.js';
import { navigate } from './router.js';
import { QtyControl } from './CartWidgets.jsx';
import { EmptyState } from './Layout.jsx';

// Cart: items, coupons, bill, address, "Place order".
export default function CartPage({ token, cartApi }) {
  const { cart, setQty, applyCoupon, removeCoupon, clearLocal } = cartApi;
  const [coupons, setCoupons] = useState([]);
  const [code, setCode] = useState('');
  const [msg, setMsg] = useState('');
  const [placing, setPlacing] = useState(false);
  const [error, setError] = useState('');
  // One key per checkout attempt: a double tap on "Place order" sends the same key -> the same order.
  const checkoutKey = useRef(crypto.randomUUID());

  useEffect(() => {
    api('/api/coupons', { token }).then(r => setCoupons(r.coupons)).catch(() => {});
  }, [token, cart?.bill?.subtotal]);

  if (!cart) return <div className="c-page"><div className="c-skeleton tall" /></div>;
  if (!cart.item_count) {
    return <EmptyState icon="🛒" title="Your cart is empty" text="You can go to the home page to view more restaurants."
                       action={<button className="c-btn c-btn-primary c-btn-inline" onClick={() => navigate('/')}>See restaurants near you</button>} />;
  }

  async function apply(c) {
    setMsg('');
    try { await applyCoupon(c); setCode(''); } catch (e) { setMsg(e.message); }
  }

  async function placeOrder() {
    setPlacing(true);
    setError('');
    try {
      const order = await api('/api/cart/checkout', { token, method: 'POST', headers: { 'Idempotency-Key': checkoutKey.current } });
      clearLocal();
      navigate(`/orders/${order.id}`);
    } catch (e) {
      setError(e.message);
      setPlacing(false);
    }
  }

  const b = cart.bill;
  return (
    <div className="c-page c-cart">
      <div className="c-cart-main">
        <section className="c-card c-pad-card">
          <div className="c-cart-rest">
            <span className="c-cart-rest-emoji">{cart.restaurant.emoji || '🍽️'}</span>
            <div>
              <h2>{cart.restaurant.name}</h2>
              <p className="c-muted">{cart.restaurant.area}</p>
            </div>
          </div>
          {cart.items.map(i => (
            <div key={i.menu_item_id} className="c-cart-line">
              <span className={`c-diet ${i.veg ? 'veg' : 'nonveg'}`} />
              <span className="c-cart-name">{i.name}{!i.available && <small className="c-error-text"> (not available)</small>}</span>
              <QtyControl qty={i.quantity} onChange={q => setQty({ id: i.menu_item_id }, q)} />
              <b className="c-cart-price">₹{Number(i.line_total).toFixed(0)}</b>
            </div>
          ))}
          <button className="c-link c-mt" onClick={() => navigate(`/r/${cart.restaurant.id}`)}>+ Add more items</button>
        </section>

        <section className="c-card c-pad-card">
          <h3>Offers & coupons</h3>
          {b.coupon ? (
            <div className={`c-coupon-applied ${b.coupon.applied ? '' : 'warn'}`}>
              <span>🏷️ <b>{b.coupon.code}</b> · {b.coupon.message}</span>
              <button className="c-link" onClick={removeCoupon}>Remove</button>
            </div>
          ) : (
            <div className="c-coupon-input">
              <input className="c-input" placeholder="Enter coupon code" value={code} maxLength={30}
                     onChange={e => setCode(e.target.value.toUpperCase())} />
              <button className="c-btn c-btn-outline c-btn-inline" disabled={!code} onClick={() => apply(code)}>Apply</button>
            </div>
          )}
          {msg && <p className="c-error">{msg}</p>}
          <div className="c-coupon-list">
            {coupons.map(c => (
              <div key={c.code} className={`c-coupon ${c.eligible ? '' : 'off'}`}>
                <div>
                  <b>{c.code}</b> <span className="c-muted">· {c.title}</span>
                  <small>{c.eligible ? c.description : c.message}</small>
                </div>
                <button className="c-link" disabled={!c.eligible || b.coupon?.code === c.code} onClick={() => apply(c.code)}>
                  {b.coupon?.code === c.code ? 'Applied' : 'Apply'}
                </button>
              </div>
            ))}
          </div>
        </section>
      </div>

      <aside className="c-cart-side">
        <section className="c-card c-pad-card">
          <h3>Deliver to</h3>
          {cart.deliver_to ? (
            <p className="c-address"><b>{cart.deliver_to.label}</b> · {cart.deliver_to.line}, {cart.deliver_to.area}</p>
          ) : <p className="c-error">Add an address in your profile</p>}
          <button className="c-link" onClick={() => navigate('/profile')}>Change</button>
        </section>

        <section className="c-card c-pad-card">
          <h3>Bill details</h3>
          <div className="c-bill"><span>Item total</span><span>₹{Number(b.subtotal).toFixed(2)}</span></div>
          {Number(b.discount) > 0 && <div className="c-bill green"><span>Coupon discount</span><span>−₹{Number(b.discount).toFixed(2)}</span></div>}
          <div className="c-bill"><span>Delivery fee</span><span>{Number(b.delivery_fee) === 0 ? <b className="green">FREE</b> : `₹${Number(b.delivery_fee).toFixed(2)}`}</span></div>
          <div className="c-bill"><span>GST & charges (5%)</span><span>₹{Number(b.taxes).toFixed(2)}</span></div>
          <div className="c-bill total"><span>To pay</span><span>₹{Number(b.total).toFixed(2)}</span></div>
          {error && <p className="c-error">{error}</p>}
          <button className="c-btn c-btn-primary" disabled={!cart.can_checkout || placing} onClick={placeOrder}>
            {placing ? 'Placing order…' : `Place order · ₹${Number(b.total).toFixed(0)}`}
          </button>
          <p className="c-fine">Next: pay securely (demo payment provider).</p>
        </section>
      </aside>
    </div>
  );
}
