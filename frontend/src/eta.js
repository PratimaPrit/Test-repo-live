export function deliveryEstimate(order, now = Date.now()) {
  if (!order) return { value: '—', note: 'Create an order to see its estimate' };
  if (order.status === 'CANCELLED') return { value: 'Cancelled', note: 'No delivery expected' };
  if (order.status === 'DELIVERED') return { value: 'Delivered', note: 'Delivery complete' };
  if (Number.isFinite(order.eta_seconds) && order.eta_seconds >= 0) {
    return { value: `${Math.ceil(order.eta_seconds / 60)} min`, note: 'Estimated from rider location' };
  }
  const target = Date.parse(order.promised_delivery_at);
  if (!Number.isFinite(target)) return { value: 'Pending', note: 'Waiting for a delivery estimate' };
  const clock = new Date(target).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' });
  const minutes = Math.ceil((target - now) / 60000);
  return minutes > 0
    ? { value: `~${minutes} min`, note: `Initial delivery target: ${clock}${order.rider_id ? ' · Rider ETA unavailable' : ''}` }
    : { value: 'Delayed', note: `Original target: ${clock} · Updated ETA pending` };
}
