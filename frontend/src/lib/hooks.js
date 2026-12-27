import { useEffect, useState } from 'react';
import { api } from './api.js';

function currentRoute() {
  return location.pathname.slice(1).split('/');
}

/** Opens a page of the site without loading it again. */
export function navigate(path) {
  history.pushState(null, '', path);
  window.dispatchEvent(new PopStateEvent('popstate'));
  window.scrollTo(0, 0);
}

/** The page in the address bar, as its parts. */
export function useRoute() {
  const [route, setRoute] = useState(currentRoute);
  useEffect(() => {
    const changed = () => setRoute(currentRoute());
    window.addEventListener('popstate', changed);
    return () => window.removeEventListener('popstate', changed);
  }, []);
  return route;
}

/** Loads something again and again. */
export function usePoll(fetcher, every, inputs) {
  const [state, setState] = useState({ data: null, error: '' });
  const [round, setRound] = useState(0);
  useEffect(() => {
    let active = true;
    let timer;
    async function tick() {
      try {
        const data = await fetcher();
        if (active) setState({ data, error: '' });
      } catch (e) {
        if (active) setState(old => ({ ...old, error: e.message }));
      }
      if (active) timer = setTimeout(tick, every);
    }
    tick();
    return () => {
      active = false;
      clearTimeout(timer);
    };
  }, [...inputs, round]);
  return { ...state, refresh: () => setRound(old => old + 1) };
}

/** The orders of an account, kept fresh. */
export function useOrders(account, every = 2500) {
  const { data, ...rest } = usePoll(() => api('/orders', { token: account.token }), every, [account.token]);
  return { orders: data?.orders ?? null, ...rest };
}

/** Follows one order live. */
export function useTracking(id, token) {
  const [order, setOrder] = useState(null);
  const [error, setError] = useState('');
  const [live, setLive] = useState(false);

  async function refresh() {
    setOrder(await api(`/orders/${id}`, { token }));
  }

  useEffect(() => {
    let active = true;
    let socket;
    let timer;
    async function connect() {
      try {
        const { ticket } = await api('/tracking/tickets', { body: { order_id: id }, token });
        if (!active) return;
        const scheme = location.protocol === 'https:' ? 'wss' : 'ws';
        socket = new WebSocket(`${scheme}://${location.host}/ws/tracking?ticket=${encodeURIComponent(ticket)}`);
        socket.onopen = () => socket.send(JSON.stringify({ type: 'subscribe', order_id: id }));
        socket.onmessage = event => {
          const { type, data } = JSON.parse(event.data);
          if (type === 'heartbeat') socket.send(JSON.stringify({ type: 'pong' }));
          else if (data?.id === id && active) {
            setOrder(data);
            setLive(true);
            setError('');
          }
        };
        socket.onclose = retry;
      } catch (e) {
        if (active) setError(e.status === 404 ? "We couldn't find it. It may be from an earlier visit." : e.message);
        retry();
      }
    }
    function retry() {
      if (!active) return;
      setLive(false);
      clearTimeout(timer);
      timer = setTimeout(connect, 3000);
    }
    connect();
    return () => {
      active = false;
      clearTimeout(timer);
      socket?.close();
    };
  }, [id, token]);

  return { order, error, live, refresh };
}
