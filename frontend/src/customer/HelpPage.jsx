import { useEffect, useRef, useState } from 'react';
import { api } from '../api.js';

const QUICK = ['Where is my order?', 'Why is my order late?', 'When will it arrive?'];

// Support chat: answers come from POST /api/support/ask. Status, delay reason and ETA in the reply are
// read from the database; only the sentence may be written by the AI.
export default function HelpPage({ token }) {
  const [orders, setOrders] = useState([]);
  const [orderId, setOrderId] = useState(new URLSearchParams(window.location.search).get('order') || '');
  const [messages, setMessages] = useState([
    { from: 'bot', text: 'Hi! I can tell you where your order is and why it might be late. Pick an order and ask away.' },
  ]);
  const [text, setText] = useState('');
  const [busy, setBusy] = useState(false);
  const body = useRef(null);

  useEffect(() => {
    api('/api/orders/mine', { token }).then(r => {
      setOrders(r.orders);
      if (!orderId && r.orders[0]) setOrderId(r.orders[0].id);
    }).catch(() => {});
  }, [token]);

  // Scroll only inside the chat box, never the whole page.
  useEffect(() => { if (body.current) body.current.scrollTop = body.current.scrollHeight; }, [messages, busy]);

  async function ask(question) {
    if (!question.trim() || !orderId) return;
    setMessages(m => [...m, { from: 'me', text: question }]);
    setText('');
    setBusy(true);
    try {
      const r = await api('/api/support/ask', { token, method: 'POST', body: { order_id: orderId, question } });
      setMessages(m => [...m, {
        from: 'bot', text: r.answer,
        facts: [`Status: ${r.status.replaceAll('_', ' ').toLowerCase()}`, `Delay: ${r.delay_reason.replaceAll('_', ' ').toLowerCase()}`,
          r.eta_seconds != null ? `ETA ~${Math.max(1, Math.round(r.eta_seconds / 60))} min` : null].filter(Boolean),
        source: r.answer_source,
      }]);
    } catch (e) {
      setMessages(m => [...m, { from: 'bot', text: e.message }]);
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="c-page c-narrow-wide">
      <h1 className="c-title">Help & support</h1>
      {orders.length === 0 ? <p className="c-muted">Place an order first, then ask about it here.</p> : (
        <div className="c-card c-chat">
          <div className="c-chat-head">
            <span>💬 Support</span>
            <select className="c-pill" value={orderId} onChange={e => setOrderId(e.target.value)}>
              {orders.map(o => <option key={o.id} value={o.id}>{o.restaurant.name} · #{o.id.slice(0, 8).toUpperCase()}</option>)}
            </select>
          </div>
          <div className="c-chat-body" ref={body}>
            {messages.map((m, i) => (
              <div key={i} className={`c-bubble ${m.from} c-rise`}>
                <p>{m.text}</p>
                {m.facts && <div className="c-facts">{m.facts.map(f => <span key={f}>{f}</span>)}</div>}
                {m.source && <small>{m.source === 'llm' ? 'Written by AI from your order data' : 'Answer from your order data'}</small>}
              </div>
            ))}
            {busy && <div className="c-bubble bot"><p className="c-typing"><span /><span /><span /></p></div>}
          </div>
          <div className="c-quick">
            {QUICK.map(q => <button key={q} className="c-pill" disabled={busy} onClick={() => ask(q)}>{q}</button>)}
          </div>
          <form className="c-chat-input" onSubmit={e => { e.preventDefault(); ask(text); }}>
            <input className="c-input" placeholder="Type your question" value={text} maxLength={500} onChange={e => setText(e.target.value)} />
            <button className="c-btn c-btn-primary c-btn-inline" disabled={busy || !text.trim()}>Send</button>
          </form>
        </div>
      )}
    </div>
  );
}
