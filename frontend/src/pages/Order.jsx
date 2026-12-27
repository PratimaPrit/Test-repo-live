import React, { useMemo, useRef, useState } from 'react';
import { api, pay } from '../lib/api.js';
import { clock, headline, isOpen, isPaid, minutes, money, orderNumber, paymentLabel, refundText } from '../lib/format.js';
import { useTracking } from '../lib/hooks.js';
import { KITCHEN } from '../lib/kitchen.js';
import { Icon } from '../parts/icons.jsx';
import Map from '../parts/Map.jsx';
import { Action, Dialog, Empty, Link, notify } from '../parts/ui.jsx';

const STEPS = [
  ['PLACED', 'Order placed'],
  ['ACCEPTED', 'Cooking'],
  ['READY', 'Ready for pickup'],
  ['PICKED_UP', 'On the way'],
  ['DELIVERED', 'Delivered'],
];

export default function Order({ id, session }) {
  const token = session.customer.token;
  const { order, error, live, refresh } = useTracking(id, token);
  const [cancelling, setCancelling] = useState(false);
  const places = useMemo(() => order && placesOf(order), [order]);

  if (!order) {
    return error
      ? <Empty title="We can't show this order"><p>{error}</p><Link className="button primary" href="/">Back to the menu</Link></Empty>
      : <p className="quiet page" role="status">Loading your order…</p>;
  }

  const open = isOpen(order);
  const step = STEPS.findIndex(([status]) => status === order.status);

  async function cancel() {
    await api(`/orders/${id}/status`, { body: { status: 'CANCELLED' }, token });
    setCancelling(false);
    await refresh();
  }

  return (
    <div className="page follow">
      <div className="follow-map">
        <Map label="Your order on the map" places={places} />
      </div>

      <div className="follow-side">
        <section className="card">
          <p className="quiet">Order {orderNumber(id)}</p>
          <h1 aria-live="polite">{headline(order)}</h1>
          {open && isPaid(order) && (
            <p className="eta">
              <strong>{minutes(order.eta_seconds)} min</strong>
              <span>Arrives around {clock(Date.now() + order.eta_seconds * 1000)}<br />{order.eta_method === 'LIVE_TRAFFIC' ? 'With live traffic ©TomTom' : 'Estimated time'}</span>
            </p>
          )}
          {order.status === 'CANCELLED' && <p>{refundText(order)}</p>}
          {open && !isPaid(order) && (
            <Action onClick={async () => { await pay(order); await refresh(); }}>Pay {money(order.total)}</Action>
          )}
          {step >= 0 && (
            <ol className="steps">
              {STEPS.map(([status, text], i) => (
                <li key={status} className={i < step || order.status === 'DELIVERED' ? 'done' : i === step ? 'now' : ''} aria-current={i === step ? 'step' : undefined}>
                  <span className="dot">{(i < step || order.status === 'DELIVERED') && <Icon name="check" />}</span>{text}
                </li>
              ))}
            </ol>
          )}
          {open && !live && <p className="quiet" role="status">Reconnecting to live updates…</p>}
        </section>

        <section className="card">
          <h2>What you ordered</h2>
          <ul className="lines">
            {order.items.map((item, i) => (
              <li key={i}><span>{item.quantity} × {item.name}</span><span className="amount">{money(item.unit_price * item.quantity)}</span></li>
            ))}
          </ul>
          <div className="between total"><span>{paymentLabel(order)}</span><strong>{money(order.total)}</strong></div>
          <p className="quiet">Delivery to {order.delivery_address}</p>
          {['PLACED', 'ACCEPTED'].includes(order.status) && (
            <button type="button" className="button quiet-button" onClick={() => setCancelling(true)}>Cancel order</button>
          )}
          {!open && <Link className="button primary" href="/">Order again</Link>}
        </section>

        <Help id={id} token={token} />
      </div>

      {cancelling && (
        <Dialog title="Cancel this order?" onClose={() => setCancelling(false)}>
          <p>{isPaid(order) ? `You'll get ${money(order.total)} back.` : "You haven't paid yet, so there's nothing to refund."}</p>
          <div className="buttons"><Action kind="primary" onClick={cancel}>Cancel order</Action></div>
        </Dialog>
      )}
    </div>
  );
}

function placesOf(order) {
  const places = [
    { ...KITCHEN, kind: 'store', label: KITCHEN.name },
    { ...order.delivery_location, kind: 'home', label: 'Your door' },
  ];
  if (Number.isFinite(order.rider?.lat)) places.push({ ...order.rider, kind: 'rider', label: 'Your rider' });
  return places;
}

function Help({ id, token }) {
  const [talk, setTalk] = useState([]);
  const [question, setQuestion] = useState('');
  const [waiting, setWaiting] = useState(false);
  const next = useRef(0);

  async function ask(text) {
    if (!text.trim() || waiting) return;
    const key = next.current++;
    setQuestion('');
    setWaiting(true);
    setTalk(old => [...old, { key, question: text }]);
    try {
      const { answer } = await api('/support/ask', { body: { order_id: id, question: text }, token });
      setTalk(old => old.map(entry => (entry.key === key ? { ...entry, answer } : entry)));
    } catch (e) {
      setTalk(old => old.filter(entry => entry.key !== key));
      setQuestion(text);
      notify(e.message);
    } finally {
      setWaiting(false);
    }
  }

  return (
    <section className="card">
      <h2>Need help?</h2>
      <div className="talk" aria-live="polite">
        {talk.map(entry => (
          <React.Fragment key={entry.key}>
            <p className="mine">{entry.question}</p>
            <p className="theirs">{entry.answer ?? 'One moment…'}</p>
          </React.Fragment>
        ))}
      </div>
      {!talk.length && (
        <div className="buttons">
          {['Where is my order?', 'Why is it late?'].map(text => (
            <button key={text} type="button" className="button secondary" onClick={() => ask(text)}>{text}</button>
          ))}
        </div>
      )}
      <form className="ask" onSubmit={event => { event.preventDefault(); ask(question); }}>
        <input aria-label="Your question" placeholder="Ask about your order" maxLength={500} value={question} onChange={event => setQuestion(event.target.value)} />
        <button type="submit" className="button primary" disabled={waiting || !question.trim()}>Ask</button>
      </form>
    </section>
  );
}
