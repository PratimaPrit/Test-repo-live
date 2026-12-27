const RUPEES = new Intl.NumberFormat('en-IN', { style: 'currency', currency: 'INR', maximumFractionDigits: 2 });
const CLOCK = new Intl.DateTimeFormat('en-IN', { hour: 'numeric', minute: '2-digit' });

export const STATUS = {
  PLACED: 'Placed',
  ACCEPTED: 'Cooking',
  READY: 'Ready',
  PICKED_UP: 'On the way',
  DELIVERED: 'Delivered',
  CANCELLED: 'Cancelled',
};

export function money(amount) {
  return RUPEES.format(amount).replace(/\.00$/, '');
}

export function clock(time) {
  return CLOCK.format(new Date(time));
}

export function minutes(seconds) {
  return Math.max(1, Math.ceil(seconds / 60));
}

export function distance(metres) {
  return metres < 950 ? `${Math.max(10, Math.round(metres / 10) * 10)} m` : `${(metres / 1000).toFixed(1)} km`;
}

/** The short number people use for an order. */
export function orderNumber(id) {
  return id.slice(0, 6).toUpperCase();
}

export function itemsText(items) {
  return items.map(item => `${item.quantity} × ${item.name}`).join(', ');
}

export function isPaid(order) {
  return order.payment_status === 'SUCCEEDED';
}

export function isOpen(order) {
  return !['DELIVERED', 'CANCELLED'].includes(order.status);
}

/** What is happening to the order, in one sentence. */
export function headline(order) {
  switch (order.status) {
    case 'PLACED':
      return isPaid(order) ? 'The kitchen has your order' : 'Your order is waiting for payment';
    case 'ACCEPTED':
      return 'Your food is being cooked';
    case 'READY':
      return order.rider_id ? 'Your rider is collecting your food' : 'Your food is ready, we are finding a rider';
    case 'PICKED_UP':
      return 'Your food is on its way';
    case 'DELIVERED':
      return 'Delivered. Enjoy your meal!';
    default:
      return 'This order was cancelled';
  }
}

export function paymentLabel(order) {
  if (order.refund_status === 'SUCCEEDED') return 'Refunded';
  if (isPaid(order)) return 'Paid';
  return order.status === 'CANCELLED' ? 'Not charged' : 'To pay';
}

export function refundText(order) {
  if (order.refund_status === 'SUCCEEDED') return `We refunded ${money(order.total)}.`;
  if (order.refund_status === 'PENDING') return `Your refund of ${money(order.total)} is on its way.`;
  return 'You were not charged.';
}
