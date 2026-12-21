import { navigate } from './router.js';

/** "ADD" when not in the cart, "− 2 +" when it is. */
export function QtyControl({ qty, onChange }) {
  if (!qty) {
    return <button className="c-add" onClick={() => onChange(1)}>ADD</button>;
  }
  return (
    <div className="c-qty">
      <button onClick={() => onChange(qty - 1)} aria-label="Remove one">−</button>
      <span>{qty}</span>
      <button onClick={() => onChange(Math.min(20, qty + 1))} aria-label="Add one">+</button>
    </div>
  );
}

/** Sticky bar at the bottom of a restaurant page while the cart has items. */
export function ViewCartBar({ cart }) {
  if (!cart?.item_count) return null;
  return (
    <button className="c-viewcart c-rise" onClick={() => navigate('/cart')}>
      <span>{cart.item_count} item{cart.item_count > 1 ? 's' : ''} | ₹{Number(cart.bill.subtotal).toFixed(0)}</span>
      <b>View cart 🛒</b>
    </button>
  );
}

/** Asked when adding from a second restaurant: one cart = one restaurant. */
export function ReplaceCartDialog({ cart, open, onYes, onNo }) {
  if (!open) return null;
  return (
    <div className="c-modal-back" onClick={onNo}>
      <div className="c-modal c-rise" onClick={e => e.stopPropagation()}>
        <h3>Replace cart items?</h3>
        <p className="c-muted">Your cart has dishes from <b>{cart?.restaurant?.name}</b>. Start a new cart with this restaurant instead?</p>
        <div className="c-modal-actions">
          <button className="c-btn c-btn-outline" onClick={onNo}>No</button>
          <button className="c-btn c-btn-primary" onClick={onYes}>Yes, start fresh</button>
        </div>
      </div>
    </div>
  );
}
