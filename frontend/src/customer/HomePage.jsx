import { useEffect, useMemo, useState } from 'react';
import { api } from '../api.js';
import { navigate } from './router.js';

const CUISINES = [
  ['North Indian', '🍛'], ['South Indian', '🥞'], ['Biryani', '🍚'], ['Italian', '🍕'],
  ['Chinese', '🥡'], ['Healthy', '🥗'], ['American', '🍔'], ['Desserts', '🍨'],
];

const BANNERS = [
  { tone: 'red', title: '50% OFF', sub: 'up to ₹100 on your first order', code: 'WELCOME50', emoji: '🎉' },
  { tone: 'saffron', title: 'Flat ₹75 OFF', sub: 'on orders above ₹399', code: 'FLAT75', emoji: '🍛' },
  { tone: 'green', title: 'Free delivery', sub: 'on your first order', code: 'FREEDELIVERY', emoji: '🛵' },
];

/** The offer strip shown on a card. Same coupons as the cart, so what we promise is what we give. */
const CARD_OFFERS = ['50% OFF up to ₹100', 'Flat ₹75 OFF', 'Free delivery'];

export default function HomePage({ address, search = '' }) {
  const [cuisine, setCuisine] = useState(null);
  const [vegOnly, setVegOnly] = useState(false);
  const [topRated, setTopRated] = useState(false);
  const [fast, setFast] = useState(false);
  const [sort, setSort] = useState('distance');
  const [restaurants, setRestaurants] = useState(null);
  const [error, setError] = useState('');

  useEffect(() => {
    const q = new URLSearchParams({ veg_only: String(vegOnly) });
    if (address?.lat) { q.set('lat', address.lat); q.set('lng', address.lng); }
    if (cuisine) q.set('cuisine', cuisine);
    setRestaurants(null);
    api(`/api/restaurants?${q}`).then(r => setRestaurants(r.restaurants)).catch(e => setError(e.message));
  }, [cuisine, vegOnly, address?.lat, address?.lng]);

  // Search, rating, speed and sort work on the loaded list in memory: O(n log n), no extra requests.
  const shown = useMemo(() => {
    if (!restaurants) return null;
    const q = search.trim().toLowerCase();
    let list = restaurants.filter(r =>
      (!q || `${r.name} ${r.cuisine ?? ''} ${r.area ?? ''}`.toLowerCase().includes(q))
      && (!topRated || Number(r.rating) >= 4.3)
      && (!fast || r.delivery_minutes <= 15));
    if (sort === 'rating') list = [...list].sort((a, b) => Number(b.rating) - Number(a.rating));
    if (sort === 'time') list = [...list].sort((a, b) => a.delivery_minutes - b.delivery_minutes);
    return list;
  }, [restaurants, search, topRated, fast, sort]);

  return (
    <div className="c-page">
      <section className="c-banners">
        {BANNERS.map((b, i) => (
          <div key={b.code} className={`c-banner ${b.tone} c-rise`} style={{ animationDelay: `${i * 80}ms` }}>
            <div>
              <h3>{b.title}</h3>
              <p>{b.sub}</p>
              <span className="c-code">Use {b.code}</span>
            </div>
            <span className="c-banner-emoji">{b.emoji}</span>
          </div>
        ))}
      </section>

      <h2 className="c-section-title">What's on your mind?</h2>
      <div className="c-cuisines">
        {CUISINES.map(([name, emoji]) => (
          <button key={name} className={`c-cuisine ${cuisine === name ? 'on' : ''}`} onClick={() => setCuisine(cuisine === name ? null : name)}>
            <span>{emoji}</span>
            <small>{name}</small>
          </button>
        ))}
      </div>

      <div className="c-filters">
        <button className={`c-pill ${vegOnly ? 'on' : ''}`} onClick={() => setVegOnly(v => !v)}><span className="c-veg-dot" /> Pure veg</button>
        <button className={`c-pill ${topRated ? 'on' : ''}`} onClick={() => setTopRated(v => !v)}>★ Rating 4.3+</button>
        <button className={`c-pill ${fast ? 'on' : ''}`} onClick={() => setFast(v => !v)}>⚡ Under 15 min</button>
        {cuisine && <button className="c-pill on" onClick={() => setCuisine(null)}>{cuisine} ✕</button>}
        <select className="c-pill c-sort" value={sort} onChange={e => setSort(e.target.value)} aria-label="Sort">
          <option value="distance">Sort: Nearest</option>
          <option value="rating">Sort: Rating</option>
          <option value="time">Sort: Delivery time</option>
        </select>
      </div>

      <h2 className="c-section-title">
        {shown ? `${shown.length} restaurants` : 'Restaurants'} delivering to {address?.area || 'you'}
      </h2>

      {error && <p className="c-error">{error}</p>}
      {shown === null && !error && <div className="c-grid">{[1, 2, 3, 4, 5, 6].map(i => <div key={i} className="c-skeleton" />)}</div>}
      {shown?.length === 0 && <p className="c-muted c-center c-pad">No restaurants match these filters.</p>}

      <div className="c-grid">
        {shown?.map((r, i) => (
          <button key={r.id} className="c-rest c-rise" style={{ animationDelay: `${Math.min(i, 8) * 50}ms` }}
                  onClick={() => navigate(`/r/${r.id}`)}>
            <div className={`c-rest-art tone-${tone(r.cuisine)}`}>
              <span>{r.emoji || '🍽️'}</span>
              <div className="c-offer-strip">{CARD_OFFERS[hash(r.id) % CARD_OFFERS.length]}</div>
            </div>
            <div className="c-rest-body">
              <h3>{r.name}</h3>
              <p className="c-rest-line">
                {r.rating != null && <span className="c-star">★</span>}
                {r.rating != null && <b>{Number(r.rating).toFixed(1)}</b>}
                <span className="c-dot">•</span>
                <b>{r.delivery_minutes}-{r.delivery_minutes + 5} mins</b>
              </p>
              <p className="c-muted c-ellipsis">{r.cuisine || 'Multi-cuisine'}</p>
              <p className="c-muted c-ellipsis">{r.area || 'Nearby'} · {(r.distance_m / 1000).toFixed(1)} km{r.pure_veg ? ' · Pure veg' : ''}</p>
            </div>
          </button>
        ))}
      </div>
    </div>
  );
}

function hash(text) {
  let h = 0;
  for (const ch of text || 'x') h = (h * 31 + ch.charCodeAt(0)) >>> 0;
  return h;
}

function tone(cuisine) {
  return ['peach', 'cream', 'sage'][hash(cuisine) % 3]; // 3 soft tints of the theme, no rainbow
}
