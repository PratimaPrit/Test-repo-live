import { metres } from './geo.js';

export const KITCHEN = { name: 'Tomato Kitchen', street: 'Whitefield Main Road', lat: 12.9698, lng: 77.75 };

export const HOME = { text: '24 Hagadur Road, Whitefield', lat: 12.9618, lng: 77.7483 };

export const MENU = [
  { name: 'Masala dosa', price: '149', section: 'Mains', about: 'Crisp rice crêpe, spiced potato, two chutneys' },
  { name: 'Paneer butter masala', price: '259', section: 'Mains', about: 'Soft paneer in a tomato and butter gravy' },
  { name: 'Vegetable biryani', price: '229', section: 'Mains', about: 'Basmati, saffron, peas and carrots' },
  { name: 'Margherita pizza', price: '299', section: 'Mains', about: 'Tomato, mozzarella and basil' },
  { name: 'Garlic naan', price: '69', section: 'Sides', about: 'From the clay oven, brushed with garlic butter' },
  { name: 'Tomato soup', price: '119', section: 'Sides', about: 'Roasted tomatoes, a little cream, croutons' },
  { name: 'Gulab jamun', price: '99', section: 'Sweets and drinks', about: 'Three warm dumplings in rose syrup' },
  { name: 'Mango lassi', price: '109', section: 'Sweets and drinks', about: 'Alphonso mango and yoghurt' },
];

const OTHERS = 'More from the kitchen';
const FARTHEST = 6000;

/** Whether the kitchen delivers to a place. */
export function deliversTo(place) {
  return metres(place, KITCHEN) <= FARTHEST;
}

/** The menu in sections, in the order of the kitchen. */
export function sections(items) {
  const groups = new Map();
  for (const dish of MENU) groups.set(dish.section, []);
  groups.set(OTHERS, []);
  const byName = new Map(items.map(item => [item.name, item]));
  for (const dish of MENU) {
    const item = byName.get(dish.name);
    if (item) groups.get(dish.section).push({ ...item, about: dish.about });
    byName.delete(dish.name);
  }
  for (const item of byName.values()) groups.get(OTHERS).push(item);
  return [...groups].filter(([, dishes]) => dishes.length);
}
