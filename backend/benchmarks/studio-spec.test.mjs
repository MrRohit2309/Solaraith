import test from 'node:test';
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {mkdtempSync,writeFileSync,readFileSync,mkdirSync} from 'node:fs';
import {tmpdir} from 'node:os';
import {join} from 'node:path';
import {spawnSync} from 'node:child_process';
import {plan} from '../studio/spec.mjs';
import {sageSchema} from '../studio/sage.mjs';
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

test('native specification describes the actual record controls and stable storage slots',()=>{
  const first=create('Track samples with name, quantity, email and date. Statuses: new and done.');
  const {sage}=first;
  assert.equal(sage.specificationVersion,1);
  assert.equal(sage.generatorVersion,'studio-templates/1');
  assert.deepEqual(sage.provenance,{policy:'NATIVE',planning:'deterministic',source:'deterministic'});
  const [entity]=sage.entities;
  assert.deepEqual(entity.fields.map(f=>f.constraints.type),['text','number','email','date','choice']);
  assert.deepEqual(entity.fields[1].constraints,{type:'number',min:0,max:1000000000,step:1});
  assert.deepEqual(entity.operations,['create','read','update','delete']);
  assert.deepEqual(entity.filter,[entity.fields[4].id]);
  assert.deepEqual(entity.search,entity.fields.map(f=>f.id));
  assert.deepEqual(entity.sort,[entity.fields[0].id]);
  assert.equal(sage.pages[0].route,'#records-0');
  const second=modify(first,'Add tasks. Add locations with name and address. Use green and a sidebar.');
  assert.deepEqual(second.sage.entities.find(e=>e.id===entity.id),entity);
  assert.deepEqual(second.sage.pages.find(p=>p.entity===entity.id),sage.pages[0]);
  assert.equal(second.storage,first.storage);
  assert.equal(second.navigation,'sidebar');
  assert.equal(second.theme,'green');
});

test('legacy specs restore unchanged and acquire the contract only on a new version',()=>{
  const {sage,...legacy}=create('A library with loans');
  assert.deepEqual(plan({...params,previous:legacy,restore:true}),legacy);
  const updated=modify(legacy,'Add a dashboard');
  assert.equal(updated.sage.specificationVersion,1);
  assert.deepEqual(plan({...params,previous:updated,restore:true}),updated);
  const tampered=structuredClone(updated);
  tampered.sage.pages.pop();
  assert.throws(()=>plan({...params,previous:tampered,restore:true}));
  assert.throws(()=>plan({...params,key:randomUUID(),previous:updated,restore:true}));
  assert.throws(()=>modify({...updated,sage:{...sage,specificationVersion:2}},'Add bookings'));
});

test('unsupported features are explicit even when some requirements compile',()=>{
  const result=create('Build a task dashboard with overdue statistics, login, Stripe payments and a PostgreSQL backend.');
  assert.deepEqual(result.sage.unsupported,['authentication','payments','server','overdue']);
  assert.ok(result.modules.includes('board'));
  assert.ok(result.limitations.some(v=>v.includes('overdue')));
  assert.deepEqual(modify(result,'Use green').sage.unsupported,result.sage.unsupported);
  assert.throws(()=>modify(result,'Add email notifications'),/Message delivery/);
  assert.deepEqual(create('Build a task board without authentication and no payments.').sage.unsupported,[]);
  assert.deepEqual(create('No authentication, payments or backend. Build a library.').sage.unsupported,[]);
  assert.ok(create('A holographic telescope').sage.unsupported.includes('unknown'));
});

test('provider provenance is supplied outside the AI patch and never granted by it',()=>{
  const proposal={add:['board'],theme:'keep',navigation:'keep',collections:[]};
  const request={...params,prompt:'Organize tasks',proposal,policy:'NATIVE'};
  assert.throws(()=>plan(request));
  assert.throws(()=>plan({...request,planner:'deterministic'}));
  assert.throws(()=>plan({...request,planner:'openai-compatible'}));
  assert.throws(()=>plan({...request,planner:'ollama',proposal:{...proposal,policy:'HYBRID'}}));
  assert.equal(plan({...request,planner:'ollama'}).sage.provenance.planning,'ollama');
  const remote=plan({...request,policy:'HYBRID',planner:'openai-compatible'});
  assert.deepEqual(remote.sage.provenance,{policy:'HYBRID',planning:'openai-compatible',source:'deterministic'});
});

test('contract rejects dangling field, page and relationship references',()=>{
  const {sage}=create('Track orders with name and price. Track customers with name and email.');
  const [a,b]=sage.entities;
  const relation={from:a.id,field:a.fields[0].id,to:b.id,cardinality:'many-to-one'};
  assert.ok(sageSchema.safeParse({...sage,relationships:[relation]}).success);
  for (const change of [
    {entities:[a,a]}, {entities:[{...a,fields:[a.fields[0],a.fields[0]]},b]},
    {entities:[{...a,filter:['missing']},b]}, {pages:[{...sage.pages[0],entity:'missing'}]},
    {relationships:[{...relation,field:'missing'}]}, {relationships:[{...relation,to:'missing'}]}
  ]) assert.equal(sageSchema.safeParse({...sage,...change}).success,false);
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
