export type Entry = { id: string; values: string[] };
export type Data = {
  schema: 1;
  lists: Record<string, Entry[]>;
  cart: Record<string, number>;
  orders: { total: number; items: string; quantities: Record<string,number> }[];
  wishes: string[]; loans: string[]; holds: string[]; history: string[]; bookings: string[];
  budget: number;
};
export function empty(): Data {
  return { schema: 1, lists: {}, cart: {}, orders: [], wishes: [], loans: [], holds: [], history: [], bookings: [], budget: 0 };
}
export function edit(data: Data, key: string, row: Entry, remove=false): Data {
  const list = data.lists[key] || [];
  const next = remove ? list.filter(r => r.id !== row.id) : list.some(r=>r.id===row.id)
    ? list.map(r => r.id===row.id ? row : r) : [...list,row];
  return { ...data, lists: { ...data.lists, [key]: next } };
}
export function toggle(list:string[], id:string) {
  return list.includes(id) ? list.filter(v=>v!==id) : [...list,id];
}
export type Item = { name: string; category: string; subtitle: string; price: number; stock: number; art: string };
export function stock(data: Data, item: Item) {
  return item.stock - data.orders.reduce((n,o)=>n+(o.quantities[item.name]||0),0);
}
export function quantity(data:Data, item:Item, delta:number):Data {
  const cart = {...data.cart};
  const n = Math.min(stock(data,item),Math.max(0,(cart[item.name]||0)+delta));
  if (n) cart[item.name] = n; else delete cart[item.name];
  return {...data,cart};
}
export function total(data: Data, items: Item[]) {
  return items.reduce((sum,i)=>sum+(data.cart[i.name]||0)*i.price,0);
}
export function checkout(data:Data, items:Item[]):Data {
  const amount = total(data,items);
  if (!amount || items.some(i=>(data.cart[i.name]||0)>stock(data,i))) return data;
  return {...data,cart:{},orders:[...data.orders,{total:amount,items:Object.entries(data.cart).map(([k,n])=>n+' × '+k).join(', '),quantities:data.cart}]};
}
export function borrow(data: Data, item:Item): Data {
  if (!item.stock) return data;
  const returning = data.loans.includes(item.name);
  return {...data,loans:toggle(data.loans,item.name),holds:data.holds.filter(v=>v!==item.name),
    history:[(returning?'Returned · ':'Borrowed · ')+item.name,...data.history]};
}
export function balance(rows:Entry[], month:string, budget:number) {
  let income=0, expenses=0;
  for (const {values:[,kind,amount,,date]} of rows) if((kind==='Income'||kind==='Expense') && date?.startsWith(month) && Number.isFinite(Number(amount))) {
    const cents=Math.round(Number(amount)*100);
    if(kind==='Income') income+=cents; else expenses+=cents;
  }
  return {income:income/100,expenses:expenses/100,net:(income-expenses)/100,over:budget>0 && expenses>Math.round(budget*100)};
}
