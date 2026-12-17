import assert from 'node:assert/strict';
import {empty,edit} from './src/logic.ts';
import {invalid,initialValue} from './src/fields.ts';
import model from './src/model.json' with {type:'json'};
const e=model.sage.entities[0];
assert.deepEqual(model.routes,model.sage.pages.map(page=>page.id));
assert.deepEqual(model.collections[0].fields,e.fields.map(f=>f.name));
for(const field of e.fields) {
  assert.equal(Boolean(invalid(field,'')),field.required);
  if(field.default!==undefined)assert.equal(invalid(field,initialValue(field)),'');
  if(field.constraints.type==='choice')assert.ok(invalid(field,'!'));
}
const row={id:'test',values:e.fields.map(initialValue)};
const data=edit(empty(),e.id,row);
assert.deepEqual(data.lists[e.id],[row]);
assert.deepEqual(edit(data,e.id,row,true).lists[e.id],[]);
console.log('Typed form and collection checks passed');
