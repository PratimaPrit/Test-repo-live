import React from 'react';

/** The same spread of points on every visit. */
function scatter(count, radius, seed) {
  let value = seed;
  function next() {
    value = (value * 16807) % 2147483647;
    return value / 2147483647;
  }
  return Array.from({ length: count }, () => {
    const angle = next() * Math.PI * 2;
    const away = Math.sqrt(next()) * radius;
    return { x: 100 + Math.cos(angle) * away, y: 100 + Math.sin(angle) * away, turn: next() * 180, pick: next() };
  });
}

function Leaf({ x, y, turn, size = 1, color = '#2f7d43' }) {
  return (
    <g transform={`translate(${x} ${y}) rotate(${turn}) scale(${size})`}>
      <path d="M-14 0C-8-10 8-10 15 0 8 10-8 10-14 0Z" fill={color} />
      <path d="M-12 0H12" stroke="#1d5a2e" strokeWidth="1.2" />
    </g>
  );
}

function Plate({ color = '#fffdf8', rim = '#e9e2d6', size = 88 }) {
  return (
    <>
      <circle cx="100" cy="105" r={size} fill="#000" opacity=".1" />
      <circle cx="100" cy="100" r={size} fill={color} />
      <circle cx="100" cy="100" r={size - 13} fill="none" stroke={rim} strokeWidth="2" />
    </>
  );
}

function Bowl({ outside, food }) {
  return (
    <>
      <circle cx="100" cy="105" r="84" fill="#000" opacity=".1" />
      <circle cx="100" cy="100" r="84" fill={outside} />
      <circle cx="100" cy="100" r="70" fill="#000" opacity=".16" />
      <circle cx="100" cy="102" r="68" fill={food} />
    </>
  );
}

function Dosa() {
  return (
    <>
      <Plate color="#d9dde0" rim="#bcc3c8" />
      <g transform="rotate(-32 100 100)">
        <rect x="14" y="88" width="172" height="46" rx="23" fill="#c9822f" />
        <rect x="14" y="85" width="172" height="42" rx="21" fill="#e3a349" />
        <path d="M28 98H172M40 109H160M30 118H150" stroke="#c9822f" strokeWidth="2.5" strokeLinecap="round" opacity=".7" />
        <ellipse cx="184" cy="106" rx="7" ry="19" fill="#f0c766" />
      </g>
      <circle cx="68" cy="58" r="21" fill="#aab2b8" />
      <circle cx="68" cy="58" r="17" fill="#f7f3e4" />
      <circle cx="112" cy="44" r="18" fill="#aab2b8" />
      <circle cx="112" cy="44" r="14" fill="#c8421f" />
      <Leaf x={66} y={57} turn={30} size={0.5} />
    </>
  );
}

function Paneer() {
  const cubes = [[72, 82, 12], [108, 72, -18], [138, 98, 25], [92, 116, 40], [124, 132, -8], [66, 124, -25]];
  return (
    <>
      <Bowl outside="#8a4b22" food="#e0681f" />
      <path d="M52 100c14-30 60-46 84-20s-8 60-34 50-22-34 0-36" fill="none" stroke="#f6c79a" strokeWidth="5" strokeLinecap="round" />
      {cubes.map(([x, y, turn]) => (
        <g key={x} transform={`rotate(${turn} ${x} ${y})`}>
          <rect x={x - 12} y={y - 10} width="25" height="24" rx="4" fill="#d9b98a" />
          <rect x={x - 12} y={y - 13} width="25" height="23" rx="4" fill="#fff3da" />
        </g>
      ))}
      <Leaf x={104} y={98} turn={-30} size={0.7} />
      <Leaf x={116} y={106} turn={50} size={0.6} />
    </>
  );
}

const GRAINS = scatter(150, 62, 7);
const VEGETABLES = scatter(16, 54, 23);

function Biryani() {
  return (
    <>
      <Bowl outside="#275f58" food="#f2d28b" />
      {GRAINS.map(({ x, y, turn, pick }, i) => (
        <rect key={i} x={x - 6} y={y - 1.8} width="12" height="3.6" rx="1.8" transform={`rotate(${turn} ${x} ${y})`} fill={pick < 0.55 ? '#fff8e6' : pick < 0.85 ? '#f0a92c' : '#d9801a'} />
      ))}
      {VEGETABLES.map(({ x, y, turn, pick }, i) =>
        pick < 0.55 ? (
          <circle key={i} cx={x} cy={y} r="5" fill="#5a9c3b" />
        ) : (
          <rect key={i} x={x - 5} y={y - 5} width="10" height="10" rx="2" transform={`rotate(${turn} ${x} ${y})`} fill="#e2631d" />
        ),
      )}
      <Leaf x={92} y={88} turn={-25} size={1.05} />
      <Leaf x={112} y={92} turn={35} size={0.95} color="#3b8f50" />
    </>
  );
}

function Pizza() {
  const cheese = [[70, 76, 15], [116, 62, 17], [140, 102, 15], [112, 138, 16], [70, 126, 14], [98, 100, 12]];
  return (
    <>
      <circle cx="100" cy="106" r="88" fill="#000" opacity=".1" />
      <circle cx="100" cy="100" r="88" fill="#d08a3c" />
      <circle cx="100" cy="100" r="80" fill="#e8b064" />
      <circle cx="100" cy="100" r="71" fill="#c8321f" />
      {cheese.map(([x, y, r]) => <circle key={x + y} cx={x} cy={y} r={r} fill="#fff1d2" />)}
      {cheese.map(([x, y, r]) => <circle key={x + y} cx={x - 2} cy={y - 2} r={r * 0.6} fill="#fffaf0" />)}
      <Leaf x={94} y={74} turn={20} size={0.95} />
      <Leaf x={128} y={122} turn={-50} size={0.9} />
      <Leaf x={72} y={102} turn={80} size={0.85} />
      <path d="M100 12V188M24 56 176 144M24 144 176 56" stroke="#7d2415" strokeWidth="1.6" opacity=".45" />
    </>
  );
}

const CHAR = scatter(15, 48, 41);

function Naan() {
  return (
    <>
      <Plate color="#8a5a34" rim="#74482a" />
      <path d="M58 40c30-20 74 0 92 42s6 82-28 84-84-34-90-74c-3-24 8-40 26-52Z" fill="#b97a35" />
      <path d="M60 37c30-20 74 0 91 41s6 80-28 82-82-34-88-73c-3-23 8-39 25-50Z" fill="#efc98c" />
      {CHAR.map(({ x, y, turn, pick }, i) => (
        <ellipse key={i} cx={x - 4} cy={y} rx={4 + pick * 7} ry={3 + pick * 4} transform={`rotate(${turn} ${x} ${y})`} fill="#b06d2b" opacity=".75" />
      ))}
      <Leaf x={84} y={78} turn={10} size={0.45} />
      <Leaf x={112} y={104} turn={70} size={0.45} />
      <Leaf x={98} y={132} turn={-40} size={0.45} />
      <Leaf x={126} y={136} turn={20} size={0.4} />
    </>
  );
}

function Soup() {
  return (
    <>
      <Bowl outside="#f4eee2" food="#d5391f" />
      <path d="M100 66a36 36 0 1 1-34 48c-6-26 16-40 34-32s16 32 0 32" fill="none" stroke="#ffe3cb" strokeWidth="6" strokeLinecap="round" />
      {[[128, 74, 20], [142, 92, -30], [122, 94, 50]].map(([x, y, turn]) => (
        <rect key={x} x={x - 8} y={y - 8} width="16" height="16" rx="3" transform={`rotate(${turn} ${x} ${y})`} fill="#d99a4e" stroke="#b3732c" strokeWidth="2" />
      ))}
      <Leaf x={84} y={134} turn={-20} size={0.8} />
    </>
  );
}

function Jamun() {
  return (
    <>
      <Bowl outside="#e8b7ad" food="#e9a64a" />
      {[[78, 84], [124, 90], [96, 130]].map(([x, y]) => (
        <g key={x}>
          <circle cx={x} cy={y + 3} r="26" fill="#7a3413" opacity=".5" />
          <circle cx={x} cy={y} r="25" fill="#7b3614" />
          <path d={`M${x - 14} ${y - 8}q8-12 20-9`} stroke="#c07a45" strokeWidth="4" strokeLinecap="round" fill="none" />
          <path d={`M${x - 3} ${y + 4}l6-3M${x + 4} ${y + 8}l5 1`} stroke="#9cc05a" strokeWidth="3.4" strokeLinecap="round" />
        </g>
      ))}
    </>
  );
}

function Lassi() {
  return (
    <>
      <Plate color="#c98f57" rim="#b57b45" size={86} />
      <circle cx="100" cy="100" r="58" fill="#fff" opacity=".85" />
      <circle cx="100" cy="100" r="50" fill="#f7b32b" />
      <path d="M72 96c10-20 44-24 54-4s-12 34-28 28" fill="none" stroke="#ffd97c" strokeWidth="7" strokeLinecap="round" />
      <path d="M86 84l12 4M108 112l10-6M92 116l4 9" stroke="#c8421f" strokeWidth="2.6" strokeLinecap="round" />
      <path d="M118 78 168 24" stroke="#1f6b3b" strokeWidth="9" strokeLinecap="round" />
      <path d="M118 78 168 24" stroke="#fff" strokeWidth="3" strokeDasharray="7 9" />
    </>
  );
}

function Special() {
  return (
    <>
      <Plate />
      <circle cx="100" cy="100" r="46" fill="#e8b064" />
      <circle cx="100" cy="100" r="36" fill="#d5391f" />
      <Leaf x={92} y={94} turn={-30} />
      <Leaf x={110} y={108} turn={40} size={0.9} />
    </>
  );
}

const PICTURES = {
  'Masala dosa': Dosa,
  'Paneer butter masala': Paneer,
  'Vegetable biryani': Biryani,
  'Margherita pizza': Pizza,
  'Garlic naan': Naan,
  'Tomato soup': Soup,
  'Gulab jamun': Jamun,
  'Mango lassi': Lassi,
};

/** A dish seen from above. */
export default function Dish({ name }) {
  const Picture = PICTURES[name] ?? Special;
  return (
    <svg className="dish" viewBox="0 0 200 200" aria-hidden="true">
      <Picture />
    </svg>
  );
}
