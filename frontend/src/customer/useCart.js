import { useCallback, useEffect, useState } from 'react';
import { api } from '../api.js';

// The cart lives on the server; this hook keeps a copy for the screens and sends every change back.
// The server recomputes the bill each time, so prices and totals are never trusted from the browser.
export function useCart(token) {
  const [cart, setCart] = useState(null);
  const [pendingReplace, setPendingReplace] = useState(null); // { item, qty, cartRestaurant }
  const [error, setError] = useState('');

  const refresh = useCallback(() => {
    if (!token) return;
    api('/api/cart', { token }).then(setCart).catch(e => setError(e.message));
  }, [token]);

  useEffect(() => { refresh(); }, [refresh]);

  const quantityOf = id => cart?.items?.find(i => i.menu_item_id === id)?.quantity || 0;

  async function setQty(item, qty, replace = false) {
    setError('');
    try {
      setCart(await api('/api/cart/items', { token, method: 'PUT', body: { menu_item_id: item.id, quantity: qty, replace } }));
      setPendingReplace(null);
    } catch (e) {
      if (e.code === 'CART_OTHER_RESTAURANT') setPendingReplace({ item, qty });
      else setError(e.message);
    }
  }

  async function applyCoupon(code) {
    setCart(await api('/api/cart/coupon', { token, method: 'PUT', body: { code } }));
  }

  async function removeCoupon() {
    setCart(await api('/api/cart/coupon', { token, method: 'DELETE' }));
  }

  return {
    cart, error, refresh, quantityOf, setQty, applyCoupon, removeCoupon,
    count: cart?.item_count || 0,
    pendingReplace,
    confirmReplace: () => pendingReplace && setQty(pendingReplace.item, pendingReplace.qty, true),
    cancelReplace: () => setPendingReplace(null),
    clearLocal: () => setCart({ items: [], item_count: 0 }),
  };
}
