import React, { useMemo } from 'react';
import { api } from '../lib/api.js';
import { distance, itemsText, money, orderNumber } from '../lib/format.js';
import { metres } from '../lib/geo.js';
import { useOrders, usePoll } from '../lib/hooks.js';
import { KITCHEN } from '../lib/kitchen.js';
import { hasArrived, openDeliveries, openOffers, stopOf } from '../lib/rider.js';
import { save, useStored } from '../lib/store.js';
import Map from '../parts/Map.jsx';
import { Action } from '../parts/ui.jsx';

export default function Rider({ session }) {
  const { rider } = session;
  const online = useStored('online', true);
  const position = useStored('position', KITCHEN);
  const { orders, error, refresh } = useOrders(rider);
  const offers = usePoll(() => openOffers(session), 2000, [rider.token]);
  const deliveries = openDeliveries(orders ?? []);
  const target = deliveries.find(order => order.status === 'PICKED_UP')?.delivery_location;

  const places = useMemo(() => {
    const found = [{ ...KITCHEN, kind: 'store', label: KITCHEN.name }, { ...position, kind: 'rider', label: 'You' }];
    if (target) found.push({ ...target, kind: 'home', label: 'Customer' });
    return found;
  }, [position, target?.lat, target?.lng]);

  async function reply(offer, answer) {
    await api(`/riders/${rider.id}/offers/${offer.offer_id}/${answer}`, { method: 'POST', token: rider.token });
    offers.refresh();
    refresh();
  }

  async function move(order, status) {
    await api(`/orders/${order.id}/status`, { body: { status }, token: rider.token });
    refresh();
  }

  const open = offers.data ?? [];
  const toKitchen = hasArrived(position, KITCHEN) ? 'You are already there.' : `It is ${distance(metres(position, KITCHEN))} from you.`;
  return (
    <div className="page follow">
      <div className="follow-map"><Map label="You on the map" places={places} /></div>
      <div className="follow-side">
        <div className="between">
          <h1>{online ? "You're online" : "You're offline"}</h1>
          <label className="switch">
            <input type="checkbox" role="switch" checked={online} onChange={event => save('online', event.target.checked)} />
            <span>{online ? 'Go offline' : 'Go online'}</span>
          </label>
        </div>
        {error && <p className="warning" role="alert">{error}</p>}

        {open.map(offer => (
          <section key={offer.offer_id} className="card offer" aria-live="assertive">
            <h2>New delivery</h2>
            <p>Collect it at {KITCHEN.name}, {KITCHEN.street}. {toKitchen}</p>
            <div className="buttons">
              <Action onClick={() => reply(offer, 'accept')}>Accept</Action>
              <Action kind="quiet-button" onClick={() => reply(offer, 'reject')}>Decline</Action>
            </div>
          </section>
        ))}

        {deliveries.map(order => {
          const collected = order.status === 'PICKED_UP';
          const stop = stopOf(order);
          const arrived = hasArrived(position, stop);
          return (
            <section key={order.id} className="card">
              <div className="between"><p className="quiet">Order {orderNumber(order.id)}</p><p className="quiet">{money(order.total)}, paid</p></div>
              <h2>{collected ? `Take it to ${order.delivery_address}` : `Collect it at ${KITCHEN.name}`}</h2>
              <p>{itemsText(order.items)}</p>
              <p className="quiet" role="status">{arrived ? "You're there." : `${distance(metres(position, stop))} to go`}</p>
              <div className="buttons">
                {collected
                  ? <Action disabled={!arrived} onClick={() => move(order, 'DELIVERED')}>Delivered</Action>
                  : <Action disabled={!arrived} onClick={() => move(order, 'PICKED_UP')}>Picked up</Action>}
              </div>
            </section>
          );
        })}

        {!open.length && !deliveries.length && (
          <p className="quiet">{online ? 'New deliveries show up here. Keep this page open.' : 'Go online to get deliveries.'}</p>
        )}
      </div>
    </div>
  );
}
