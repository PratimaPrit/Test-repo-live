import React, { useState } from 'react';
import { api } from '../lib/api.js';
import { clock, isPaid, itemsText, money, orderNumber, STATUS } from '../lib/format.js';
import { useOrders, usePoll } from '../lib/hooks.js';
import { KITCHEN, sections } from '../lib/kitchen.js';
import Dish from '../parts/Dish.jsx';
import { Action, Link, notify } from '../parts/ui.jsx';

export default function Restaurant({ session, tab }) {
  const { restaurant } = session;
  return (
    <div className="page">
      <div className="between">
        <h1>{KITCHEN.name}</h1>
        <nav className="tabs" aria-label="Restaurant">
          <Link href="/restaurant" aria-current={tab ? undefined : 'page'}>Orders</Link>
          <Link href="/restaurant/menu" aria-current={tab ? 'page' : undefined}>Menu</Link>
        </nav>
      </div>
      {tab === 'menu' ? <MenuEditor restaurant={restaurant} /> : <Board restaurant={restaurant} />}
    </div>
  );
}

function Board({ restaurant }) {
  const { orders, error, refresh } = useOrders(restaurant);
  if (!orders) return <p className="quiet" role="status">{error || 'Loading orders…'}</p>;

  async function move(order, status) {
    await api(`/orders/${order.id}/status`, { body: { status }, token: restaurant.token });
    refresh();
  }

  const paid = orders.filter(isPaid).reverse();
  const columns = [
    ['New', paid.filter(order => order.status === 'PLACED'), 'New orders show up here.', order => (
      <>
        <Action onClick={() => move(order, 'ACCEPTED')}>Accept</Action>
        <Action kind="quiet-button" onClick={() => move(order, 'CANCELLED')}>Decline</Action>
      </>
    )],
    ['Cooking', paid.filter(order => order.status === 'ACCEPTED'), 'Nothing on the stove.', order => (
      <Action onClick={() => move(order, 'READY')}>Food is ready</Action>
    )],
    ['Ready for pickup', paid.filter(order => order.status === 'READY'), 'Nothing is waiting.', order => (
      <p className="quiet">{order.rider_id ? 'A rider is coming to collect it.' : 'Finding a rider…'}</p>
    )],
  ];
  const left = orders.filter(order => ['PICKED_UP', 'DELIVERED', 'CANCELLED'].includes(order.status));

  return (
    <>
      {error && <p className="warning" role="alert">{error}</p>}
      <div className="board">
        {columns.map(([title, found, empty, actions]) => (
          <section key={title} aria-label={title}>
            <h2>{title} <span className="count">{found.length}</span></h2>
            {!found.length && <p className="quiet">{empty}</p>}
            {found.map(order => (
              <article key={order.id} className="card ticket">
                <div className="between"><strong>{orderNumber(order.id)}</strong><span className="quiet">{clock(order.created_at)}</span></div>
                <ul>{order.items.map((item, i) => <li key={i}><b>{item.quantity} ×</b> {item.name}</li>)}</ul>
                <div className="between"><span className="quiet">Paid</span><strong>{money(order.total)}</strong></div>
                <div className="buttons">{actions(order)}</div>
              </article>
            ))}
          </section>
        ))}
      </div>
      {left.length > 0 && (
        <section className="earlier">
          <h2>Earlier orders</h2>
          <table>
            <thead><tr><th>Order</th><th>Items</th><th>Status</th><th className="amount">Total</th></tr></thead>
            <tbody>
              {left.map(order => (
                <tr key={order.id}>
                  <td>{orderNumber(order.id)}</td><td>{itemsText(order.items)}</td>
                  <td><span className={`status status-${order.status}`}>{STATUS[order.status]}</span></td><td className="amount">{money(order.total)}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>
      )}
    </>
  );
}

function MenuEditor({ restaurant }) {
  const { token } = restaurant;
  const path = `/restaurants/${restaurant.id}/menu`;
  const { data, error, refresh } = usePoll(() => api(path, { token }), 10_000, [token]);
  const [dish, setDish] = useState({ name: '', price: '' });
  if (!data) return <p className="quiet" role="status">{error || 'Loading the menu…'}</p>;

  async function change(item, body) {
    try {
      await api(`${path}/${item.id}`, { method: 'PATCH', body, token });
      refresh();
    } catch (e) {
      notify(e.message);
    }
  }

  async function add() {
    await api(path, { body: dish, token });
    setDish({ name: '', price: '' });
    refresh();
  }

  return (
    <div className="narrow">
      <ul className="editor">
        {sections(data.items).flatMap(([, dishes]) => dishes).map(item => (
          <li key={item.id}>
            <Dish name={item.name} />
            <strong>{item.name}</strong>
            <label className="price">
              <span className="hidden">Price of {item.name}</span>₹
              <input
                key={item.price}
                inputMode="decimal"
                defaultValue={item.price}
                onBlur={event => Number(event.target.value) !== item.price && change(item, { price: event.target.value })}
                onKeyDown={event => event.key === 'Enter' && event.target.blur()}
              />
            </label>
            <label className="switch">
              <input type="checkbox" role="switch" checked={item.available} onChange={event => change(item, { available: event.target.checked })} />
              <span>{item.available ? 'On sale' : 'Sold out'}</span>
            </label>
          </li>
        ))}
      </ul>
      <section className="card">
        <h2>Add a dish</h2>
        <div className="add-dish">
          <label>Name<input value={dish.name} maxLength={80} onChange={event => setDish({ ...dish, name: event.target.value })} /></label>
          <label>Price in ₹<input inputMode="decimal" value={dish.price} onChange={event => setDish({ ...dish, price: event.target.value })} /></label>
          <Action disabled={!dish.name.trim() || !(Number(dish.price) > 0)} onClick={add}>Add dish</Action>
        </div>
      </section>
    </div>
  );
}
