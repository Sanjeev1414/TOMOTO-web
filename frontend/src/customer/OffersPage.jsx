import { useEffect, useState } from 'react';
import { api } from '../api.js';

const ICON = { WELCOME50: '🎉', FLAT75: '💸', FREEDELIVERY: '🛵' };

export default function OffersPage({ token, cartApi }) {
  const [coupons, setCoupons] = useState([]);
  const [msg, setMsg] = useState('');

  useEffect(() => {
    api('/api/coupons', { token }).then(r => setCoupons(r.coupons)).catch(e => setMsg(e.message));
  }, [token, cartApi.cart?.bill?.subtotal]);

  async function apply(code) {
    setMsg('');
    try {
      await cartApi.applyCoupon(code);
      setMsg(`${code} applied to your cart`);
    } catch (e) {
      setMsg(e.message);
    }
  }

  return (
    <div className="c-page c-narrow-wide">
      <h1 className="c-title">Offers for you</h1>
      {msg && <p className="c-note">{msg}</p>}
      <div className="c-offer-cards">
        {coupons.map((c, i) => (
          <article key={c.code} className="c-card c-offer-card c-rise" style={{ animationDelay: `${i * 60}ms` }}>
            <span className="c-offer-icon">{ICON[c.code] || '🏷️'}</span>
            <div className="c-offer-body">
              <h3>{c.title}</h3>
              <p className="c-muted">{c.description}</p>
              <span className="c-code-dark">{c.code}</span>
              {!c.eligible && <small className="c-muted">{c.message}</small>}
            </div>
            <button className="c-btn c-btn-outline c-btn-inline" disabled={!cartApi.count || !c.eligible} onClick={() => apply(c.code)}>
              {cartApi.count ? 'Apply' : 'Add items first'}
            </button>
          </article>
        ))}
      </div>
    </div>
  );
}
