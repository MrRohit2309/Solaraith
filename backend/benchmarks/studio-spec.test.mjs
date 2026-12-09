import test from 'node:test';
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {mkdtempSync,writeFileSync,readFileSync,mkdirSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {spawnSync} from 'node:child_process';
import {plan} from '../studio/spec.mjs';
const params={name:'Local test fixture',key:randomUUID()};
const create=prompt=>plan({...params,prompt});
const modify=(previous,prompt)=>plan({...params,prompt,previous});

test('new entities, status transitions and multiple collections derive from the request',()=>{
  const result=create('Track instruments with name, quantity and owner. Statuses: new, loaned and returned.');
  assert.deepEqual(result.collections,[{name:'Instruments',fields:['Name','Quantity','Owner','Status'],states:['New','Loaned','Returned']}]);
  const second=modify(result,'Add locations with name, contact and address.');
  assert.equal(second.collections[1].name,'Locations');
  assert.deepEqual(result.routes,['records-0']);
  assert.deepEqual(second.routes,['records-0','records-1']);
});
test('capabilities compose without domain-specific project identifiers',()=>{
  const result=create('A restaurant with bookings, cart, wishlist and inventory management');
  for(const key of ['menu','bookings','cart','orders','wishlist','catalog'])assert.ok(result.routes.includes(key));
  assert.equal(result.collections[0].name,'Inventory');
});
test('validated mock planner patch preserves existing requirements',()=>{
  const previous=create('Build a kanban task board');
  const proposal={add:['dashboard'],theme:'green',navigation:'keep',collections:[{name:'Bins',fields:['Code','Quantity']}]};
  const next=plan({...params,prompt:'Add bins and a dashboard',previous,proposal});
  assert.deepEqual(next.routes,['board','dashboard','records-0']);
  assert.equal(next.purpose,previous.purpose);
  assert.equal(next.theme,'green');
  assert.equal(next.navigation,previous.navigation);
});
test('unknown code, commands, paths and invalid capabilities cannot pass the AI contract',()=>{
  const valid={add:[],theme:'keep',navigation:'keep',collections:[]};
  for(const bad of [{path:'../../index.html'},{command:'whoami'},{source:'alert(1)'},{add:['script']},{collections:[{name:'<script>',fields:['x']}]}])
    assert.throws(()=>plan({...params,prompt:'Test request',proposal:{...valid,...bad}}));
});
test('incompatible field changes leave the initial model unchanged',()=>{
  const first=create('Track entries with name and group.');
  assert.throws(()=>modify(first,'Add entries with price and code.'),/migration/);
  assert.deepEqual(first.collections[0].fields,['Name','Group']);
});
test('the compiler rejects an invalid TypeScript candidate in an independent fixture',()=>{
  const work=mkdtempSync(join(tmpdir(),'solaraith-negative-'));
  mkdirSync(join(work,'src'));
  const file=join(work,'src/logic.ts');
  const original=readFileSync(new URL('../studio/templates/logic.ts',import.meta.url),'utf8');
  writeFileSync(file,original+'\nconst invalidFixture: number = "bad";\n');
  const result=spawnSync(process.execPath,[new URL('../../node_modules/typescript/bin/tsc',import.meta.url).pathname.split('%20').join(' '),'--target','es2022','--noEmit','--strict',file],{cwd:work,encoding:'utf8'});
  assert.notEqual(result.status,0);
  assert.match(result.stdout,/TS2322/);
  assert.equal(readFileSync(new URL('../studio/templates/logic.ts',import.meta.url),'utf8'),original);
});
