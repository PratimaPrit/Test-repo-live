import { api } from './api.js';
import { metres, moveTowards } from './geo.js';
import { KITCHEN } from './kitchen.js';
import { load, save } from './store.js';

const PING_EVERY = 5000;
const METRES_PER_SECOND = 10;
const ARRIVED_WITHIN = 30;

/** Where the rider goes with an order. */
export function stopOf(order) {
  return order.status === 'PICKED_UP' ? order.delivery_location : KITCHEN;
}

/** The orders a rider has to finish, oldest first. */
export function openDeliveries(orders) {
  return orders.filter(order => ['READY', 'PICKED_UP'].includes(order.status)).reverse();
}

/** The next place on the way of the rider. */
export function nextStop(deliveries) {
  const next = deliveries.find(order => order.status === 'READY') ?? deliveries[0];
  return next ? stopOf(next) : KITCHEN;
}

export function hasArrived(position, place) {
  return metres(position, place) <= ARRIVED_WITHIN;
}

/** Offers for this restaurant. Others are declined. */
export async function openOffers({ rider, restaurant }) {
  const { offers } = await api(`/riders/${rider.id}/offers`, { token: rider.token });
  if (!offers.length) return offers;
  const { orders } = await api('/orders', { token: restaurant.token });
  const ours = new Set(orders.map(order => order.id));
  for (const offer of offers.filter(found => !ours.has(found.order_id))) {
    await api(`/riders/${rider.id}/offers/${offer.offer_id}/reject`, { method: 'POST', token: rider.token });
  }
  return offers.filter(offer => ours.has(offer.order_id));
}

/** Moves the rider and reports the position, from one tab at a time. */
async function ride({ rider }) {
  const last = load('rodeAt', 0);
  const seconds = (Date.now() - last) / 1000;
  if (!load('online', true) || seconds * 1000 < PING_EVERY) return;
  save('rodeAt', Date.now());
  const { orders } = await api('/orders', { token: rider.token });
  const target = nextStop(openDeliveries(orders));
  const position = moveTowards(load('position'), target, METRES_PER_SECOND * Math.min(seconds, 10));
  save('position', position);
  await api(`/riders/${rider.id}/location`, { body: position, token: rider.token });
}

/** Keeps the rider on the road while the site is open. */
export function startRiding(session) {
  const timer = setInterval(() => {
    navigator.locks.request('tomato-rider', { ifAvailable: true }, lock => lock && ride(session)).catch(() => {});
  }, 1000);
  return () => clearInterval(timer);
}
