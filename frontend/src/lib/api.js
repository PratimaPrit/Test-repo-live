import { save } from './store.js';

const UNREACHABLE = "We can't reach Tomato right now. Check your connection and try again.";

/** Calls the backend, with POST when there is a body. */
export async function api(path, { method, body, token, headers } = {}) {
  const request = {
    method: method ?? (body === undefined ? 'GET' : 'POST'),
    headers: { 'Content-Type': 'application/json', ...(token && { Authorization: 'Bearer ' + token }), ...headers },
    body: typeof body === 'string' ? body : JSON.stringify(body),
  };
  const response = await fetch('/api' + path, request).catch(() => null);
  const result = await response?.json().catch(() => null);
  if (!result) throw new Error(UNREACHABLE);
  if (response.status === 401 && token) save('session', null);
  if (!response.ok) {
    const message = result.error?.message ?? 'Something went wrong. Please try again.';
    throw Object.assign(new Error(message), { status: response.status });
  }
  return result;
}

/** Pays for an order. */
export async function pay(order) {
  const body = JSON.stringify({
    id: crypto.randomUUID(),
    type: 'payment.succeeded',
    data: { order_id: order.id, amount: order.total },
  });
  const time = Math.floor(Date.now() / 1000);
  const encoder = new TextEncoder();
  const algorithm = { name: 'HMAC', hash: 'SHA-256' };
  const secret = await crypto.subtle.importKey('raw', encoder.encode('whsec_aiopen_r2_test'), algorithm, false, ['sign']);
  const signature = await crypto.subtle.sign('HMAC', secret, encoder.encode(`${time}.${body}`));
  const hex = Array.from(new Uint8Array(signature), byte => byte.toString(16).padStart(2, '0')).join('');
  await api('/payments/webhook', { body, headers: { 'X-Signature': `t=${time},v1=${hex}` } });
}
