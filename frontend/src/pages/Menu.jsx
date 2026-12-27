import React, { useRef, useState } from 'react';
import { api, pay } from '../lib/api.js';
import { money } from '../lib/format.js';
import { navigate, usePoll } from '../lib/hooks.js';
import { deliversTo, HOME, KITCHEN, sections } from '../lib/kitchen.js';
import { save, useStored } from '../lib/store.js';
import Dish from '../parts/Dish.jsx';
import Map from '../parts/Map.jsx';
import { Action, Dialog, notify, Stepper } from '../parts/ui.jsx';

const NOTHING = {};

export default function Menu({ session }) {
  const { customer, restaurant } = session;
  const cart = useStored('cart', NOTHING);
  const saved = useStored('address', HOME);
  const address = deliversTo(saved) ? saved : HOME;
  const [moving, setMoving] = useState(false);
  const attempt = useRef({});
  const cartPanel = useRef(null);
  const menu = usePoll(() => api(`/restaurants/${restaurant.id}/menu`, { token: customer.token }), 10_000, [customer.token]);

  const groups = sections(menu.data?.items ?? []);
  const chosen = groups.flatMap(([, dishes]) => dishes).filter(dish => dish.available && cart[dish.id]);
  const count = chosen.reduce((sum, item) => sum + cart[item.id], 0);
  const total = chosen.reduce((sum, item) => sum + item.price * cart[item.id], 0);

  function change(id, quantity) {
    const { [id]: _, ...others } = cart;
    save('cart', quantity > 0 ? { ...others, [id]: quantity } : others);
  }

  async function order() {
    const body = JSON.stringify({
      restaurant_id: restaurant.id,
      items: chosen.map(item => ({ menu_item_id: item.id, quantity: cart[item.id] })),
      delivery_address: address.text,
      delivery_location: { lat: address.lat, lng: address.lng },
    });
    if (attempt.current.body !== body) attempt.current = { body, key: crypto.randomUUID() };
    const placed = await api('/orders', { body, token: customer.token, headers: { 'Idempotency-Key': attempt.current.key } });
    attempt.current = {};
    save('cart', {});
    navigate(`/order/${placed.id}`);
    await pay(placed).catch(e => notify(e.message));
  }

  return (
    <>
      <section className="hero">
        <div className="hero-words">
          <h1>{KITCHEN.name}</h1>
          <p>Dosas, curries and pizza from {KITCHEN.street}, cooked when you order and brought to your door in Whitefield.</p>
          <button type="button" className="address" onClick={() => setMoving(true)}>
            <span>Deliver to</span> <strong>{address.text}</strong> <u>Change</u>
          </button>
        </div>
        <div className="hero-dishes">
          <Dish name="Vegetable biryani" />
          <Dish name="Margherita pizza" />
          <Dish name="Paneer butter masala" />
        </div>
      </section>

      <div className="shop">
        <div>
          {!menu.data && <p className="quiet" role="status">{menu.error || 'Loading the menu…'}</p>}
          {groups.map(([title, dishes]) => (
            <section key={title} className="menu-section">
              <h2>{title}</h2>
              <ul className="dishes">
                {dishes.map(dish => (
                  <li key={dish.id} className={dish.available ? 'dish-card' : 'dish-card sold-out'}>
                    <div className="dish-picture"><Dish name={dish.name} /></div>
                    <div className="dish-words">
                      <h3>{dish.name}</h3>
                      {dish.about && <p>{dish.about}</p>}
                      <div className="between">
                        <strong>{money(dish.price)}</strong>
                        {!dish.available ? <span className="quiet">Sold out</span>
                          : cart[dish.id] ? <Stepper name={dish.name} value={cart[dish.id]} onChange={value => change(dish.id, value)} />
                            : <button type="button" className="button secondary" aria-label={`Add ${dish.name}`} onClick={() => change(dish.id, 1)}>Add</button>}
                      </div>
                    </div>
                  </li>
                ))}
              </ul>
            </section>
          ))}
        </div>

        <aside className="cart" ref={cartPanel} aria-label="Your order">
          <h2>Your order</h2>
          {!count && <p className="quiet">Add a dish to start your order.</p>}
          <ul className="lines">
            {chosen.map(item => (
              <li key={item.id}>
                <span>{item.name}</span>
                <Stepper name={item.name} value={cart[item.id]} onChange={value => change(item.id, value)} />
                <span className="amount">{money(item.price * cart[item.id])}</span>
              </li>
            ))}
          </ul>
          {count > 0 && (
            <>
              <div className="between total"><span>Total</span><strong>{money(total)}</strong></div>
              <Action onClick={order}>Order and pay {money(total)}</Action>
            </>
          )}
        </aside>
      </div>

      {count > 0 && (
        <button type="button" className="cart-bar" onClick={() => cartPanel.current.scrollIntoView({ behavior: 'smooth' })}>
          <span>{count} {count === 1 ? 'item' : 'items'} · {money(total)}</span>
          <span>View order</span>
        </button>
      )}
      {moving && <AddressDialog address={address} onClose={() => setMoving(false)} />}
    </>
  );
}

function AddressDialog({ address, onClose }) {
  const [draft, setDraft] = useState(address);
  const reachable = deliversTo(draft);
  function submit(event) {
    event.preventDefault();
    save('address', { ...draft, text: draft.text.trim() });
    onClose();
  }
  return (
    <Dialog title="Where should we deliver?" onClose={onClose}>
      <form onSubmit={submit}>
        <label>
          Address
          <input value={draft.text} maxLength={200} required pattern=".*\S.*" onChange={event => setDraft({ ...draft, text: event.target.value })} />
        </label>
        <p className="quiet">Click the map to put the pin on your door.</p>
        <Map label="Choose your door on the map" places={[{ kind: 'home', lat: draft.lat, lng: draft.lng, label: 'Your door' }]} onPick={place => setDraft(old => ({ ...old, ...place }))} />
        {!reachable && <p className="warning" role="alert">That's too far for us. We deliver up to 6 km from the kitchen.</p>}
        <button type="submit" className="button primary" disabled={!reachable}>Deliver here</button>
      </form>
    </Dialog>
  );
}
