import React, { useEffect, useRef } from 'react';
import L from 'leaflet';
import 'leaflet/dist/leaflet.css';
import { iconMarkup } from './icons.jsx';

const TILES = 'https://tile.openstreetmap.org/{z}/{x}/{y}.png';
const CREDIT = '&copy; <a href="https://www.openstreetmap.org/copyright">OpenStreetMap</a> contributors';

/** A map with a marker for each place. */
export default function Map({ places, label, onPick, fitKey = '' }) {
  const host = useRef(null);
  const map = useRef(null);
  const markers = useRef({});
  const pick = useRef(onPick);
  pick.current = onPick;

  useEffect(() => {
    const created = L.map(host.current, { scrollWheelZoom: false, zoomControl: false });
    L.control.zoom({ position: 'bottomright' }).addTo(created);
    L.tileLayer(TILES, { maxZoom: 19, attribution: CREDIT }).addTo(created);
    created.setView([places[0].lat, places[0].lng], 15);
    created.on('click', event => pick.current?.({ lat: event.latlng.lat, lng: event.latlng.lng }));
    created.on('zoomstart', () => host.current?.classList.add('zooming'));
    created.on('zoomend', () => host.current?.classList.remove('zooming'));
    const resize = new ResizeObserver(() => created.invalidateSize());
    resize.observe(host.current);
    map.current = created;
    return () => {
      resize.disconnect();
      created.remove();
      markers.current = {};
    };
  }, []);

  useEffect(() => {
    const shown = new Set(places.map(place => place.kind));
    for (const kind of Object.keys(markers.current)) {
      if (shown.has(kind)) continue;
      markers.current[kind].remove();
      delete markers.current[kind];
    }
    for (const { kind, lat, lng, label: title } of places) {
      const known = markers.current[kind];
      if (known) known.setLatLng([lat, lng]);
      else {
        const icon = L.divIcon({ className: `pin pin-${kind}`, html: iconMarkup(kind), iconSize: [38, 38] });
        const marker = L.marker([lat, lng], { icon, alt: title, zIndexOffset: kind === 'rider' ? 1000 : 0 });
        markers.current[kind] = marker.addTo(map.current).bindTooltip(title, { direction: 'top', offset: [0, -18] });
      }
    }
  }, [places]);

  const kinds = places.map(place => place.kind).join();
  useEffect(() => {
    const bounds = L.latLngBounds(places.map(place => [place.lat, place.lng]));
    map.current.fitBounds(bounds, { padding: [56, 56], maxZoom: 16 });
  }, [kinds, fitKey]);

  return <div className={onPick ? 'map map-pick' : 'map'} ref={host} role="region" aria-label={label} />;
}
