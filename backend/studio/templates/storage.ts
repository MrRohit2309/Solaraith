import { empty, type Data } from './logic';
import model from './model.json';
const key='demo:v1:'+model.key;
export function load():Data {
  try {
    const v=JSON.parse(localStorage.getItem(key)||'null');
    const strings=(a:unknown)=>Array.isArray(a)&&a.every(s=>typeof s==='string');
    const counts=(a:unknown)=>a && typeof a==='object' && !Array.isArray(a) && Object.values(a).every(n=>Number.isSafeInteger(n)&&n>0);
    if (v?.schema===1 && counts(v.cart) && Number.isFinite(v.budget) && v.budget>=0 &&
      [v.loans,v.history,v.holds,v.wishes,v.bookings].every(strings) && Array.isArray(v.orders) &&
      v.orders.every((o:Data['orders'][number])=>counts(o.quantities)&&typeof o.items==='string'&&Number.isFinite(o.total)) &&
      v.lists && typeof v.lists==='object' && !Array.isArray(v.lists) && Object.values(v.lists).every(a=>Array.isArray(a)&&a.every(r=>typeof r.id==='string'&&strings(r.values))))
      return v;
  } catch { /* Ignore unavailable or corrupt browser storage. */ }
  return empty();
}
export function save(data:Data) {
  localStorage.setItem(key, JSON.stringify(data));
}
