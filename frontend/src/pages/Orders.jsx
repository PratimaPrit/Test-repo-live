import React from 'react';
import { clock, itemsText, money, orderNumber, STATUS } from '../lib/format.js';
import { useOrders } from '../lib/hooks.js';
import { Empty, Link } from '../parts/ui.jsx';

export default function Orders({ session }) {
  const { orders, error } = useOrders(session.customer, 5000);
  if (!orders) return <p className="quiet page" role="status">{error || 'Loading your orders…'}</p>;
  if (!orders.length) {
    return <Empty title="You haven't ordered yet"><p>Your orders show up here once you do.</p><Link className="button primary" href="/">See the menu</Link></Empty>;
  }
  return (
    <div className="page narrow">
      <h1>Your orders</h1>
      <ul className="order-list">
        {orders.map(order => (
          <li key={order.id}>
            <Link href={`/order/${order.id}`}>
              <div>
                <strong>{itemsText(order.items)}</strong>
                <span className="quiet">Order {orderNumber(order.id)}, {clock(order.created_at)}</span>
              </div>
              <span className={`status status-${order.status}`}>{STATUS[order.status]}</span>
              <strong className="amount">{money(order.total)}</strong>
            </Link>
          </li>
        ))}
      </ul>
    </div>
  );
}
