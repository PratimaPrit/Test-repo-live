import React, { useEffect, useState } from 'react';
import { createRoot } from 'react-dom/client';
import '@fontsource-variable/bricolage-grotesque';
import '@fontsource-variable/figtree';
import './style.css';
import { isPaid } from './lib/format.js';
import { useOrders, usePoll, useRoute } from './lib/hooks.js';
import { openOffers, startRiding } from './lib/rider.js';
import { openSession } from './lib/session.js';
import { useStored } from './lib/store.js';
import { Logo } from './parts/icons.jsx';
import { Empty, Notices } from './parts/ui.jsx';
import Menu from './pages/Menu.jsx';
import Order from './pages/Order.jsx';
import Orders from './pages/Orders.jsx';
import Restaurant from './pages/Restaurant.jsx';
import Rider from './pages/Rider.jsx';

function Site() {
  const session = useStored('session');
  const [error, setError] = useState('');

  function open() {
    setError('');
    openSession().catch(e => setError(e.message));
  }

  useEffect(open, [session]);

  if (error) {
    return <Empty title="Tomato isn't available right now"><p>{error}</p><button type="button" className="button primary" onClick={open}>Try again</button></Empty>;
  }
  if (!session) return <p className="quiet page" role="status">Opening the kitchen…</p>;
  return <Pages key={session.customer.id} session={session} />;
}

function Pages({ session }) {
  const [page, detail] = useRoute();
  const { orders } = useOrders(session.restaurant, 4000);
  const offers = usePoll(() => openOffers(session), 4000, [session]);
  useEffect(() => startRiding(session), [session]);

  const waiting = (orders ?? []).filter(order => order.status === 'PLACED' && isPaid(order)).length;
  const links = [
    ['', 'Order food', 0],
    ['orders', 'Your orders', 0],
    ['restaurant', 'Restaurant', waiting],
    ['rider', 'Rider', offers.data?.length ?? 0],
  ];
  const current = page === 'order' ? 'orders' : page;

  return (
    <>
      <header className="top">
        <a className="brand" href="#/" aria-label="Tomato, home"><Logo />tomato</a>
        <nav aria-label="Main">
          {links.map(([path, text, count]) => (
            <a key={path} href={`#/${path}`} aria-current={current === path ? 'page' : undefined}>
              {text}{count > 0 && <span className="count" aria-label={`${count} waiting`}>{count}</span>}
            </a>
          ))}
        </nav>
      </header>
      <main>
        {page === 'orders' ? <Orders session={session} />
          : page === 'order' ? <Order key={detail} id={detail} session={session} />
            : page === 'restaurant' ? <Restaurant session={session} tab={detail} />
              : page === 'rider' ? <Rider session={session} />
                : <Menu session={session} />}
      </main>
      <Notices />
    </>
  );
}

createRoot(document.getElementById('root')).render(<Site />);
