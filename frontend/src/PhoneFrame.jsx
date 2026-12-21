// Port 5174 ("app"): shows the same app inside a phone frame, like a mobile app on a laptop screen.
// The frame loads "/" in an iframe; inside the iframe the real app renders at phone width.
export default function PhoneFrame() {
  const local = ['localhost', '127.0.0.1'].includes(window.location.hostname);
  const phoneUrl = local ? `http://<your-laptop-ip>:${window.location.port}` : window.location.origin;
  return (
    <div className="pf-stage">
      <div className="pf-side">
        <div className="pf-logo">🍅 Tomato</div>
        <h1>The mobile app</h1>
        <p>Same app, phone layout: bottom tabs, swipeable offers, installable from the browser
          (“Add to Home screen”).</p>
        <p className="pf-hint">On your phone, open <code>{phoneUrl}</code>{local ? ' (same Wi-Fi)' : ''} and choose “Add to Home screen”.</p>
        <a href={local ? 'http://localhost:5173' : (import.meta.env.VITE_API_BASE || '/')} target="_blank" rel="noreferrer">Open the web version ↗</a>
      </div>
      <div className="pf-phone">
        <div className="pf-notch" />
        <iframe title="Tomato app" src="/" />
      </div>
    </div>
  );
}
