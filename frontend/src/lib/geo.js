const METRES_PER_DEGREE = 111_320;

/** Metres between two places. */
export function metres(a, b) {
  const north = (a.lat - b.lat) * METRES_PER_DEGREE;
  const east = (a.lng - b.lng) * METRES_PER_DEGREE * Math.cos((a.lat * Math.PI) / 180);
  return Math.hypot(north, east);
}

/** The place after moving some metres towards a target. */
export function moveTowards(from, to, distance) {
  const total = metres(from, to);
  if (total <= distance) return { lat: to.lat, lng: to.lng };
  const part = distance / total;
  return { lat: from.lat + (to.lat - from.lat) * part, lng: from.lng + (to.lng - from.lng) * part };
}
