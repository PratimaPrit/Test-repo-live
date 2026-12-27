import { useSyncExternalStore } from 'react';

const PREFIX = 'tomato.v2.';
const known = new Map();

/** Reads a saved value. */
export function load(key, fallback = null) {
  const raw = localStorage.getItem(PREFIX + key);
  if (raw === null) return fallback;
  if (known.get(key)?.raw !== raw) known.set(key, { raw, value: JSON.parse(raw) });
  return known.get(key).value;
}

/** Saves a value for every open tab. */
export function save(key, value) {
  localStorage.setItem(PREFIX + key, JSON.stringify(value));
  window.dispatchEvent(new Event('tomato-saved'));
}

function subscribe(listener) {
  window.addEventListener('storage', listener);
  window.addEventListener('tomato-saved', listener);
  return () => {
    window.removeEventListener('storage', listener);
    window.removeEventListener('tomato-saved', listener);
  };
}

/** A saved value that keeps the page up to date. */
export function useStored(key, fallback = null) {
  return useSyncExternalStore(subscribe, () => load(key, fallback));
}
