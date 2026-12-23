import { useEffect, useRef, useState } from 'react';
import { api } from '../api.js';

// The brand panel's text for each tab: customers order food, delivery partners earn by delivering.
const BRAND = {
  customer: {
    title: <>Hot food,<br /><span className="c-underline">tracked live.</span></>,
    text: 'Order from the best kitchens in Bengaluru and watch your rider on the map, minute by minute.',
    points: [['⚡', 'Nearest free rider assigned in milliseconds'], ['📍', 'Live rider location with an updating ETA'],
      ['🤖', 'AI support that only states real order facts']],
  },
  rider: {
    title: <>Ride with us,<br /><span className="c-underline">earn every trip.</span></>,
    text: 'Become a Tomato delivery partner: go online when you like, get orders near you, deliver and get paid.',
    points: [['🛵', 'Bike, scooter, EV or cycle'], ['⏱️', 'Accept an order within 30 seconds'],
      ['🗺️', 'Pickup and drop directions for every trip']],
  },
};

// Tab: "Order food" (customer) or "Deliver with Tomato" (rider). Then two steps:
// 1) phone number -> "Send OTP", 2) six code boxes -> "Verify". The tab is sent as role with the code.
export default function LoginPage({ onLogin }) {
  const [role, setRole] = useState('customer');
  const [step, setStep] = useState('phone');
  const [phone, setPhone] = useState('');
  const [digits, setDigits] = useState(['', '', '', '', '', '']);
  const [devOtp, setDevOtp] = useState(null);
  const [resendIn, setResendIn] = useState(0);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const boxes = useRef([]);

  useEffect(() => {
    if (resendIn <= 0) return undefined;
    const t = setTimeout(() => setResendIn(s => s - 1), 1000);
    return () => clearTimeout(t);
  }, [resendIn]);

  async function sendOtp(e) {
    e?.preventDefault();
    setError('');
    setBusy(true);
    try {
      const res = await api('/api/auth/otp/request', { method: 'POST', body: { phone } });
      setDevOtp(res.dev_otp || null);
      setResendIn(res.resend_after_seconds);
      setDigits(['', '', '', '', '', '']);
      setStep('otp');
      setTimeout(() => boxes.current[0]?.focus(), 50);
    } catch (err) {
      setError(err.message);
    } finally {
      setBusy(false);
    }
  }

  async function verify(code) {
    setError('');
    setBusy(true);
    try {
      const login = await api('/api/auth/otp/verify', { method: 'POST', body: { phone, otp: code, role } });
      onLogin(login);
    } catch (err) {
      setError(err.message);
      setDigits(['', '', '', '', '', '']);
      boxes.current[0]?.focus();
    } finally {
      setBusy(false);
    }
  }

  function typeDigit(i, value) {
    const v = value.replace(/\D/g, '');
    if (v.length > 1) { // pasted the whole code
      fill(v.slice(0, 6));
      return;
    }
    const next = [...digits];
    next[i] = v;
    setDigits(next);
    if (v && i < 5) boxes.current[i + 1]?.focus();
    if (next.every(d => d)) verify(next.join(''));
  }

  function fill(code) {
    const next = code.padEnd(6, '').split('').slice(0, 6);
    setDigits(next);
    if (code.length === 6) verify(code);
  }

  function onKeyDown(i, e) {
    if (e.key === 'Backspace' && !digits[i] && i > 0) boxes.current[i - 1]?.focus();
  }

  const brand = BRAND[role];
  const floaters = role === 'rider' ? ['🛵', '📦', '🗺️', '🍕', '💰', '🛵', '📍', '🍔'] : ['🍕', '🍛', '🥗', '🍔', '🍨', '🥞', '🍜', '🧋'];
  return (
    <div className={`c-login${role === 'rider' ? ' c-login-rider' : ''}`}>
      <section className="c-login-brand">
        <div className="c-logo"><span>🍅</span> Tomato{role === 'rider' && <small className="c-partner-tag">PARTNER</small>}</div>
        <h1 key={role}>{brand.title}</h1>
        <p>{brand.text}</p>
        <ul>
          {brand.points.map(([icon, text]) => <li key={text}><span>{icon}</span> {text}</li>)}
        </ul>
        <div className="c-floaters" aria-hidden="true">
          {floaters.map((e, i) => (
            <span key={`${e}${i}`} style={{ '--i': i }}>{e}</span>
          ))}
        </div>
      </section>

      <section className="c-login-panel">
        <div className="c-card c-login-card">
          {step === 'phone' && (
            <div className="c-role-tabs" role="tablist" aria-label="I want to">
              {[['customer', '🍽️', 'Order food'], ['rider', '🛵', 'Deliver & earn']].map(([key, icon, label]) => (
                <button key={key} type="button" role="tab" aria-selected={role === key}
                        className={role === key ? 'active' : ''} onClick={() => { setRole(key); setError(''); }}>
                  <span>{icon}</span> {label}
                </button>
              ))}
            </div>
          )}
          {step === 'phone' ? (
            <form onSubmit={sendOtp}>
              <h2>{role === 'rider' ? 'Delivery partner login' : 'Login or sign up'}</h2>
              <p className="c-muted">
                {role === 'rider' ? 'New partner? Sign up with your mobile, then add your vehicle details.' : "We'll send a 6-digit code to your mobile."}
              </p>
              <label className="c-label" htmlFor="phone">Mobile number</label>
              <div className="c-phone">
                <span>🇮🇳 +91</span>
                <input id="phone" inputMode="numeric" autoComplete="tel-national" placeholder="98765 43210"
                       value={phone} maxLength={14} onChange={e => setPhone(e.target.value.replace(/[^\d\s]/g, ''))} autoFocus />
              </div>
              {error && <p className="c-error">{error}</p>}
              <button className="c-btn c-btn-primary" disabled={busy || phone.replace(/\D/g, '').length < 10}>
                {busy ? 'Sending…' : 'Send OTP'}
              </button>
              <p className="c-fine">By continuing you agree to Tomato's terms. Demo app: no real SMS is sent.</p>
            </form>
          ) : (
            <div>
              <button className="c-link" onClick={() => { setStep('phone'); setError(''); }}>← Change number</button>
              <h2>Enter verification code</h2>
              <p className="c-muted">Sent to +91 {phone} · {role === 'rider' ? 'delivery partner' : 'customer'}</p>
              {devOtp && (
                <div className="c-devotp">
                  <span>Demo OTP: <b>{devOtp}</b></span>
                  <button className="c-link" onClick={() => fill(devOtp)}>Autofill</button>
                </div>
              )}
              <div className="c-otp" onPaste={e => { e.preventDefault(); fill(e.clipboardData.getData('text').replace(/\D/g, '').slice(0, 6)); }}>
                {digits.map((d, i) => (
                  <input key={i} ref={el => { boxes.current[i] = el; }} value={d} inputMode="numeric" maxLength={6}
                         aria-label={`Digit ${i + 1}`} onChange={e => typeDigit(i, e.target.value)} onKeyDown={e => onKeyDown(i, e)} />
                ))}
              </div>
              {error && <p className="c-error">{error}</p>}
              <button className="c-btn c-btn-primary" disabled={busy || digits.some(d => !d)} onClick={() => verify(digits.join(''))}>
                {busy ? 'Verifying…' : 'Verify & continue'}
              </button>
              <p className="c-muted c-center">
                {resendIn > 0 ? `Resend code in ${resendIn}s` : <button className="c-link" onClick={sendOtp}>Resend code</button>}
              </p>
            </div>
          )}
        </div>
      </section>
    </div>
  );
}
