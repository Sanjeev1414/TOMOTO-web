import { useState } from 'react';
import { api } from '../api.js';

export default function SupportView() {
  const [token, setToken] = useState('');
  const [orderId, setOrderId] = useState('');
  const [question, setQuestion] = useState('Where is my order?');
  const [answer, setAnswer] = useState(null);
  const [error, setError] = useState('');

  async function ask(e) {
    e.preventDefault();
    setError('');
    try {
      setAnswer(await api('/api/support/ask', {
        token, method: 'POST', body: { order_id: orderId || undefined, question },
      }));
    } catch (err) {
      setError(err.message);
    }
  }

  return (
    <div>
      <form className="stack" onSubmit={ask}>
        <input placeholder="customer token" value={token} onChange={e => setToken(e.target.value.trim())} required />
        <input placeholder="order id (empty = my latest order)" value={orderId} onChange={e => setOrderId(e.target.value.trim())} />
        <input value={question} onChange={e => setQuestion(e.target.value)} maxLength={500} required />
        <button>Ask</button>
      </form>
      {error && <p className="error">{error}</p>}
      {answer && (
        <div className="card">
          <p>{answer.answer}</p>
          <div className="row"><span>status (from database)</span><b>{answer.status}</b></div>
          <div className="row"><span>delay reason</span><b>{answer.delay_reason}</b></div>
          <div className="row"><span>answer written by</span><b>{answer.answer_source}</b></div>
        </div>
      )}
    </div>
  );
}
