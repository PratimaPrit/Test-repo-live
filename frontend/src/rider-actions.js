export function riderActions(order, rider) {
  const assigned = Boolean(order?.rider_id && rider?.id === order.rider_id);
  let message = 'Create an order to begin.';
  if (order) {
    if (!order.rider_id) message = order.status === 'READY'
      ? 'Wait for a delivery offer below and accept it before picking up.'
      : 'The restaurant must accept payment and mark the order READY before dispatch.';
    else if (!assigned) message = 'This order is assigned to another rider. The rider in this test session cannot pick it up or deliver it.';
    else if (order.status === 'READY') message = 'Offer accepted. Your rider can now pick up the order.';
    else if (order.status === 'PICKED_UP') message = 'Picked up. Your rider can now mark the order delivered.';
    else message = 'No delivery action is available for this order state.';
  }
  return { canPickup: assigned && order.status === 'READY', canDeliver: assigned && order.status === 'PICKED_UP', message };
}
