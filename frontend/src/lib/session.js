import { api } from './api.js';
import { KITCHEN, MENU } from './kitchen.js';
import { load, save } from './store.js';

const LIFETIME = 110 * 60 * 1000;

function isUsable(session) {
  return session?.street === KITCHEN.street && Date.now() - session.createdAt < LIFETIME;
}

/** Opens the accounts this browser works with, once for all tabs. */
export function openSession() {
  return navigator.locks.request('tomato-session', async () => {
    if (isUsable(load('session'))) return;
    const created = await api('/eval/actors', {
      body: { riders: 1, restaurants: 1, customers: 1, near: { lat: KITCHEN.lat, lng: KITCHEN.lng }, rider_capacity: 2 },
    });
    const restaurant = created.restaurants[0];
    await fillMenu(restaurant);
    save('cart', {});
    save('position', { lat: KITCHEN.lat + 0.0014, lng: KITCHEN.lng - 0.0012 });
    save('session', {
      restaurant,
      rider: created.riders[0],
      customer: created.customers[0],
      street: KITCHEN.street,
      createdAt: Date.now(),
    });
  });
}

async function fillMenu(restaurant) {
  const path = `/restaurants/${restaurant.id}/menu`;
  const token = restaurant.token;
  const [first, ...others] = MENU.map(({ name, price }) => ({ name, price }));
  const { items } = await api(path, { token });
  await api(`${path}/${items[0].id}`, { method: 'PATCH', body: first, token });
  await Promise.all(others.map(dish => api(path, { body: dish, token })));
}
