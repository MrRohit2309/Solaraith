import assert from 'node:assert/strict';
import {empty, edit, toggle, quantity, total, checkout, borrow, balance} from './src/logic.ts';
import model from './src/model.json' with { type: 'json' };
import items from './src/items.json' with { type: 'json' };
const has = key => model.modules.includes(key);
const data=empty();
assert.ok(model.routes.length);
assert.equal(new Set(model.routes).size,model.routes.length);
for(const route of model.routes) {
  const row={id:'1',values:['One']};
  const created=edit(data,route,row);
  assert.deepEqual(created.lists[route],[row]);
  const changed=edit(created,route,{...row,values:['Two']});
  assert.deepEqual(changed.lists[route][0].values,['Two']);
  assert.deepEqual(edit(changed,route,row,true),{...data,lists:{[route]:[]}});
}
assert.deepEqual(balance([{id:'task',values:['Task','High','2026-09-02','Done']}],'2026-09',0),
  {income:0,expenses:0,net:0,over:false});
const item=items[0];
if(has('cart')) {
  const cart=quantity(data,item,2);
  assert.equal(total(cart,items),2*item.price);
  assert.deepEqual(quantity(cart,item,-2).cart,{});
  assert.equal(checkout(cart,items).orders[0].total,2*item.price);
  assert.equal(quantity(data,item,999).cart[item.name],item.stock);
}
if(has('loans')) {
  const loan=borrow(data,item);
  assert.deepEqual(loan.loans,[item.name]);
  assert.equal(borrow(loan,item).history.length,2);
  assert.deepEqual(borrow(loan,item).loans,[]);
}
if(has('ledger')) {
  const rows=[['Expense','12.34'],['Income','20']].map(([kind,n])=>({id:kind,values:['',kind,n,'','2026-09-01']}));
  assert.deepEqual(balance(rows,'2026-09',10),{net:7.66,income:20,expenses:12.34,over:true});
  assert.equal(balance(rows,'2026-10',10).expenses,0);
}
assert.deepEqual(toggle(toggle([], 'one'),'one'),[]);
assert.deepEqual(JSON.parse(JSON.stringify(data)),data);
console.log('Passed state and route assertions for '+model.routes.join(', '));
