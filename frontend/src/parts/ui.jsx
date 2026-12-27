import React, { useEffect, useRef, useState } from 'react';
import { navigate } from '../lib/hooks.js';
import { Icon } from './icons.jsx';

/** Shows a short message at the bottom of the page. */
export function notify(text) {
  window.dispatchEvent(new CustomEvent('tomato-notice', { detail: text }));
}

export function Notices() {
  const [text, setText] = useState('');
  useEffect(() => {
    let timer;
    function show(event) {
      setText(event.detail);
      clearTimeout(timer);
      timer = setTimeout(() => setText(''), 6000);
    }
    window.addEventListener('tomato-notice', show);
    return () => {
      window.removeEventListener('tomato-notice', show);
      clearTimeout(timer);
    };
  }, []);
  return <div className="notices" role="status">{text && <p className="notice">{text}</p>}</div>;
}

/** A link to a page of the site. Opening it in a new tab still works. */
export function Link({ href, ...rest }) {
  function open(event) {
    if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    navigate(href);
  }
  return <a href={href} onClick={open} {...rest} />;
}

/** A button that waits for its action. */
export function Action({ onClick, kind = 'primary', disabled, children }) {
  const [busy, setBusy] = useState(false);
  async function run() {
    setBusy(true);
    try {
      await onClick();
    } catch (e) {
      notify(e.message);
    } finally {
      setBusy(false);
    }
  }
  return (
    <button type="button" className={`button ${kind}`} disabled={busy || disabled} aria-busy={busy} onClick={run}>
      {children}
    </button>
  );
}

export function Stepper({ name, value, onChange }) {
  return (
    <div className="stepper">
      <button type="button" aria-label={`Remove one ${name}`} onClick={() => onChange(value - 1)}><Icon name="minus" /></button>
      <span aria-live="polite">{value}</span>
      <button type="button" aria-label={`Add one ${name}`} disabled={value >= 20} onClick={() => onChange(value + 1)}><Icon name="plus" /></button>
    </div>
  );
}

export function Dialog({ title, onClose, children }) {
  const host = useRef(null);
  useEffect(() => {
    host.current.showModal();
  }, []);
  return (
    <dialog ref={host} onClose={onClose} onClick={event => event.target === host.current && host.current.close()}>
      <div className="dialog">
        <div className="between">
          <h2>{title}</h2>
          <button type="button" className="plain" aria-label="Close" onClick={() => host.current.close()}><Icon name="close" /></button>
        </div>
        {children}
      </div>
    </dialog>
  );
}

export function Empty({ title, children }) {
  return (
    <div className="empty">
      <h2>{title}</h2>
      {children}
    </div>
  );
}
