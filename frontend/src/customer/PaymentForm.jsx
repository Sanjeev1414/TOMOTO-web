import { useState } from 'react';

// Payment details, checked like a real checkout. SECURITY: card numbers, CVV and UPI IDs are validated
// in the browser and then thrown away. They are never sent to our server (real apps give them to a
// PCI-certified payment provider). Our server only learns "pay order X", and the money is confirmed
// by the provider's signed webhook.

const WALLETS = ['Paytm', 'PhonePe', 'Amazon Pay', 'Mobikwik'];

/** Luhn checksum: catches most mistyped card numbers. O(digits). */
export function luhnValid(digits) {
  if (!/^\d{13,19}$/.test(digits)) return false;
  let sum = 0;
  for (let i = 0; i < digits.length; i++) {
    let d = Number(digits[digits.length - 1 - i]);
    if (i % 2 === 1) { d *= 2; if (d > 9) d -= 9; }
    sum += d;
  }
  return sum % 10 === 0;
}

export function cardBrand(digits) {
  if (/^4/.test(digits)) return 'Visa';
  if (/^(5[1-5]|2[2-7])/.test(digits)) return 'Mastercard';
  if (/^3[47]/.test(digits)) return 'Amex';
  if (/^(60|65|81|82|508)/.test(digits)) return 'RuPay';
  return '';
}

/** "12/29" -> true if this month or later. */
export function expiryValid(mmYY, now = new Date()) {
  const m = /^(\d{2})\/(\d{2})$/.exec(mmYY);
  if (!m) return false;
  const month = Number(m[1]);
  const year = 2000 + Number(m[2]);
  if (month < 1 || month > 12) return false;
  return year > now.getFullYear() || (year === now.getFullYear() && month >= now.getMonth() + 1);
}

export default function PaymentForm({ amount, busy, error, onPay }) {
  const [method, setMethod] = useState('card');
  const [card, setCard] = useState({ number: '', expiry: '', cvv: '', name: '' });
  const [upi, setUpi] = useState('');
  const [wallet, setWallet] = useState('');
  const [touched, setTouched] = useState(false);

  const digits = card.number.replace(/\s/g, '');
  const brand = cardBrand(digits);
  const cvvLength = brand === 'Amex' ? 4 : 3;
  const problems = {
    number: !luhnValid(digits) && 'Enter a valid card number',
    expiry: !expiryValid(card.expiry) && 'Enter a valid expiry (MM/YY)',
    cvv: !new RegExp(`^\\d{${cvvLength}}$`).test(card.cvv) && `Enter the ${cvvLength}-digit CVV`,
    name: card.name.trim().length < 2 && 'Enter the name on the card',
    upi: !/^[a-zA-Z0-9.\-_]{2,256}@[a-zA-Z]{2,64}$/.test(upi.trim()) && 'Enter a valid UPI ID, e.g. name@okbank',
    wallet: !wallet && 'Choose a wallet',
  };
  const valid = method === 'card' ? !problems.number && !problems.expiry && !problems.cvv && !problems.name
    : method === 'upi' ? !problems.upi : !problems.wallet;

  function submit(e) {
    e.preventDefault();
    setTouched(true);
    if (!valid || busy) return;
    // Nothing sensitive leaves the browser: clear the fields, then ask the server to charge the order.
    setCard({ number: '', expiry: '', cvv: '', name: '' });
    setUpi('');
    onPay(method);
  }

  const show = field => touched && problems[field];
  return (
    <form className="c-card c-pad-card c-pay c-rise" onSubmit={submit} noValidate>
      <h3>Pay ₹{Number(amount).toFixed(2)}</h3>
      <div className="c-pay-tabs">
        {[['card', '💳 Card'], ['upi', '📱 UPI'], ['wallet', '👛 Wallet']].map(([v, t]) => (
          <button type="button" key={v} className={method === v ? 'on' : ''} onClick={() => { setMethod(v); setTouched(false); }}>{t}</button>
        ))}
      </div>

      {method === 'card' && (
        <div className="c-pay-fields">
          <label className="c-label" htmlFor="cc-number">Card number</label>
          <div className="c-card-num">
            <input id="cc-number" className="c-input" inputMode="numeric" autoComplete="cc-number" placeholder="1234 5678 9012 3456"
                   value={card.number} maxLength={23}
                   onChange={e => setCard(c => ({ ...c, number: e.target.value.replace(/\D/g, '').slice(0, 19).replace(/(\d{4})(?=\d)/g, '$1 ') }))} />
            {brand && <span className="c-brand-tag">{brand}</span>}
          </div>
          {show('number') && <small className="c-field-error">{problems.number}</small>}
          <div className="c-two">
            <div>
              <label className="c-label" htmlFor="cc-exp">Expiry</label>
              <input id="cc-exp" className="c-input" inputMode="numeric" autoComplete="cc-exp" placeholder="MM/YY" value={card.expiry} maxLength={5}
                     onChange={e => { const d = e.target.value.replace(/\D/g, '').slice(0, 4); setCard(c => ({ ...c, expiry: d.length > 2 ? `${d.slice(0, 2)}/${d.slice(2)}` : d })); }} />
              {show('expiry') && <small className="c-field-error">{problems.expiry}</small>}
            </div>
            <div>
              <label className="c-label" htmlFor="cc-cvv">CVV</label>
              <input id="cc-cvv" className="c-input" type="password" inputMode="numeric" autoComplete="cc-csc" placeholder={'•'.repeat(cvvLength)}
                     value={card.cvv} maxLength={cvvLength} onChange={e => setCard(c => ({ ...c, cvv: e.target.value.replace(/\D/g, '') }))} />
              {show('cvv') && <small className="c-field-error">{problems.cvv}</small>}
            </div>
          </div>
          <label className="c-label" htmlFor="cc-name">Name on card</label>
          <input id="cc-name" className="c-input" autoComplete="cc-name" placeholder="As printed on the card" value={card.name} maxLength={60}
                 onChange={e => setCard(c => ({ ...c, name: e.target.value }))} />
          {show('name') && <small className="c-field-error">{problems.name}</small>}
          <p className="c-fine">Test card: 4111 1111 1111 1111 · any future expiry · any CVV</p>
        </div>
      )}

      {method === 'upi' && (
        <div className="c-pay-fields">
          <label className="c-label" htmlFor="upi">UPI ID</label>
          <input id="upi" className="c-input" placeholder="yourname@okbank" value={upi} maxLength={100} onChange={e => setUpi(e.target.value)} />
          {show('upi') && <small className="c-field-error">{problems.upi}</small>}
          <p className="c-fine">You would approve the request in your UPI app (demo: approved automatically).</p>
        </div>
      )}

      {method === 'wallet' && (
        <div className="c-pay-fields c-wallets">
          {WALLETS.map(w => (
            <label key={w} className={`c-pay-opt ${wallet === w ? 'on' : ''}`}>
              <input type="radio" name="wallet" checked={wallet === w} onChange={() => setWallet(w)} /> {w}
            </label>
          ))}
          {show('wallet') && <small className="c-field-error">{problems.wallet}</small>}
        </div>
      )}

      {error && <p className="c-error">{error}</p>}
      <button className="c-btn c-btn-primary" disabled={busy}>
        {busy ? 'Processing payment…' : `Pay ₹${Number(amount).toFixed(0)} securely`}
      </button>
      <p className="c-fine">🔒 Card and UPI details never reach Tomato's servers. Demo provider, no real money.</p>
    </form>
  );
}
