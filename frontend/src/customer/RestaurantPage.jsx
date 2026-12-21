import { useEffect, useMemo, useState } from 'react';
import { api } from '../api.js';
import { navigate } from './router.js';

// One restaurant: info header, offers, veg switch, sticky category bar, menu items with ADD on the picture.
// renderItemAction(item, restaurant) draws the ADD / quantity control (the cart owns it).
export default function RestaurantPage({ id, address, renderItemAction }) {
  const [data, setData] = useState(null);
  const [vegOnly, setVegOnly] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    const q = address?.lat ? `?lat=${address.lat}&lng=${address.lng}` : '';
    api(`/api/restaurants/${encodeURIComponent(id)}${q}`).then(setData).catch(e => setError(e.message));
  }, [id, address?.lat, address?.lng]);

  const menu = useMemo(() => !data ? [] : data.menu
    .map(s => ({ ...s, items: vegOnly ? s.items.filter(i => i.veg) : s.items }))
    .filter(s => s.items.length > 0), [data, vegOnly]);

  if (error) return <div className="c-page"><p className="c-error">{error}</p></div>;
  if (!data) return <div className="c-page c-narrow-wide"><div className="c-skeleton tall" /></div>;
  const r = data.restaurant;

  return (
    <div className="c-page c-narrow-wide">
      <nav className="c-crumbs">
        <button className="c-link" onClick={() => navigate('/')}>Home</button> / <span>{r.area}</span> / <span>{r.name}</span>
      </nav>

      <section className="c-rest-head c-rise">
        <div>
          <h1>{r.name}</h1>
          <p className="c-muted">{r.cuisine}</p>
          <p className="c-muted">{r.area} · {(r.distance_m / 1000).toFixed(1)} km</p>
          <p className="c-rest-line"><b>🕒 {r.delivery_minutes}-{r.delivery_minutes + 5} mins</b><span className="c-dot">•</span>₹{r.cost_for_two ?? '—'} for two</p>
        </div>
        {r.rating != null && (
          <div className="c-rating-box">
            <b>★ {Number(r.rating).toFixed(1)}</b>
            <small>Rating</small>
          </div>
        )}
      </section>

      <div className="c-offer-row">
        <div className="c-offer-chip"><span>🏷️</span><div><b>50% OFF up to ₹100</b><small>USE WELCOME50</small></div></div>
        <div className="c-offer-chip"><span>💸</span><div><b>Flat ₹75 OFF</b><small>ABOVE ₹399 · FLAT75</small></div></div>
        <div className="c-offer-chip"><span>🛵</span><div><b>Free delivery</b><small>FIRST ORDER · FREEDELIVERY</small></div></div>
      </div>

      <div className="c-menu-bar">
        <h2>Menu</h2>
        <label className="c-switch">
          <input type="checkbox" checked={vegOnly} onChange={e => setVegOnly(e.target.checked)} />
          <span className="c-switch-track" /> Veg only
        </label>
      </div>
      <nav className="c-cat-bar">
        {menu.map(s => <a key={s.category} href={`#cat-${s.category}`}>{s.category}</a>)}
      </nav>

      {menu.map(section => (
        <section key={section.category} id={`cat-${section.category}`} className="c-menu-section">
          <h3 className="c-cat-title">{section.category} ({section.items.length})</h3>
          {section.items.map(item => (
            <article key={item.id} className="c-item">
              <div className="c-item-text">
                <span className={`c-diet ${item.veg ? 'veg' : 'nonveg'}`} title={item.veg ? 'Veg' : 'Non-veg'} />
                <h4>{item.name}</h4>
                <p className="c-price">₹{Number(item.price).toFixed(0)}</p>
                {item.description && <p className="c-muted">{item.description}</p>}
              </div>
              <div className="c-item-pic">
                <div className="c-item-emoji">{item.emoji || '🍽️'}</div>
                <div className="c-item-action">{renderItemAction ? renderItemAction(item, r) : null}</div>
              </div>
            </article>
          ))}
        </section>
      ))}
      {menu.length === 0 && <p className="c-muted c-center c-pad">No veg items here.</p>}
    </div>
  );
}
