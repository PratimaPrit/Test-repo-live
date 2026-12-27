/** The ETA as the page shows it. */
export function deliveryEstimate(order) {
  if (!order) return { value: '—', note: 'Create an order to see its estimate' };
  if (order.status === 'CANCELLED') return { value: 'Cancelled', note: 'No delivery expected' };
  if (order.status === 'DELIVERED') return { value: 'Delivered', note: 'Delivery complete' };
  const live = order.eta_method === 'LIVE_TRAFFIC';
  return { value: `${Math.ceil(order.eta_seconds / 60)} min`, note: live ? 'Live traffic ©TomTom' : 'Estimate' };
}
