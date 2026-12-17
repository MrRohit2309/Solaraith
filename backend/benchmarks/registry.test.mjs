import test from 'node:test';
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {registerHooks} from 'node:module';
import {registry,resolve,fieldSchema,validateRegistrySpecification} from '../studio/registry.mjs';
import {initialValue,invalid} from '../studio/templates/fields.ts';
import {invalid as semanticInvalid} from '../studio/templates/fields-v3.ts';
import {preset,presetNames} from '../studio/presets.mjs';
import {plan} from '../studio/spec.mjs';
import {requirementCandidate,architectureCandidate,validateApproved} from '../studio/native-review.mjs';

const key=randomUUID();
const input={key,name:'Example',prompt:'Preset: tasks'};
const approved=requirementCandidate(input);
const spec=architectureCandidate({approved}).specification;
const settings=(request,id)=>request.capabilities.find(c=>c.id===id).config;
const fields=request=>settings(request,'forms').fields;
const field=(name,domain='tasks')=>fields(preset(domain)).find(f=>f.name===name);
const reject=(change,pattern)=>{
  const request=preset('tasks');
  change(request);
  assert.throws(()=>resolve(request),pattern);
};
test('metadata is unique, executable and ordered after dependencies',()=>{
  const seen=new Set();
  for(const d of registry) {
    assert.ok(!seen.has(d.id) && d.dependencies.every(id=>seen.has(id)));
    assert.ok(d.supported && d.name && d.description && d.runtime && d.validation && d.schema);
    assert.equal(d.compiler,'studio-templates/2');
    assert.deepEqual(d.compilers,['studio-templates/2','studio-templates/3']);
    seen.add(d.id);
  }
  assert.equal(seen.size,14);
});
test('registry and capability versions are mandatory',()=>{
  reject(r=>r.registryVersion++);
  reject(r=>delete r.registryVersion);
  reject(r=>r.capabilities[0].version++);
});
test('unknown, duplicate and omitted dependencies fail closed',()=>{
  reject(r=>r.capabilities[1].id='cloud',/Unknown/);
  reject(r=>r.capabilities.push(r.capabilities[0]));
  reject(r=>r.capabilities=r.capabilities.filter(c=>c.id!=='validation'),/requires validation/);
  reject(r=>r.capabilities=r.capabilities.filter(c=>c.id!=='update'),/requires update/);
});
test('registry resolution is deterministic and every preset is independent',()=>{
  assert.equal(presetNames.length,7);
  for(const name of presetNames) {
    const a=preset(name),b=preset(name);
    b.capabilities.reverse();
    assert.deepEqual(resolve(a),resolve(b));
    fields(a)[0].name='Changed';
    assert.notEqual(fields(preset(name))[0].name,'Changed');
  }
});
test('single collection, stable slots, distinct names and field count enforced',()=>{
  reject(r=>fields(r).reverse());
  reject(r=>fields(r)[1].name='title');
  reject(r=>fields(r)[0].required=false);
  reject(r=>fields(r).push(...fields(r).slice(0,3)));
  reject(r=>settings(r,'records').relationship='many-to-one');
});
test('field schema rejects impossible lengths, formats, types and limits',()=>{
  for(const constraints of [
    {type:'script'},{type:'phone',minLength:0,maxLength:6},{type:'email',minLength:1,maxLength:4},
    {type:'text',minLength:10,maxLength:2},{type:'integer',min:0.5,max:1},
    {type:'decimal',min:15,max:10},{type:'decimal',min:0.001,max:10},{type:'choice',values:['A','a']}
  ])assert.equal(fieldSchema.safeParse({...field('Title'),constraints}).success,false);
});
test('typed defaults reject mismatched types, dates, limits and choice values',()=>{
  for(const [f,value] of [[field('Priority'),'Urgent'],[field('Due Date'),'2026-02-29'],
    [field('Price','inventory'),-1],[field('Quantity','inventory'),'2'],[field('Active','inventory'),'false'],
    [field('Email','contacts'),'invalid']])assert.equal(fieldSchema.safeParse({...f,default:value}).success,false);
  assert.equal(initialValue(field('Active','inventory')),'false');
  assert.equal(initialValue(field('Priority')),'Medium');
  assert.equal(initialValue(fieldSchema.parse({...field('Quantity','inventory'),default:0})),'0');
});
test('runtime validates required and optional values and custom errors',()=>{
  assert.ok(invalid(field('Title'),''));
  assert.equal(invalid(field('Owner'),''),'');
  assert.equal(invalid(field('Description'),'one\ntwo'),'');
  assert.ok(invalid(field('Title'),'one\ntwo'));
  const f={...field('Title'),constraints:{type:'text',minLength:2,maxLength:4},error:'Use a short title.'};
  for(const value of ['',' ','x','abcde'])assert.equal(invalid(f,value),f.error);
  assert.equal(invalid(f,'abcd'),'');
});
test('runtime phone, email, date and boolean validation rejects malformed input',()=>{
  for(const [f,ok,bad] of [[field('Phone','contacts'),'+1 555 0100','123'],[field('Email','contacts'),'a@b.co','a@'],
    [field('Due Date'),'2028-02-29','2027-02-29'],[field('Active','inventory'),'false','0']]){
    assert.equal(invalid(f,ok),'');assert.ok(invalid(f,bad));
  }
});
test('integers and two-place decimals enforce inclusive finite bounds',()=>{
  const amount=field('Amount','expenses'),quantity=field('Quantity','inventory');
  for(const value of ['0','-1','1.111','1000001','NaN','Infinity','1e2'])assert.ok(invalid(amount,value));
  assert.ok(invalid(quantity,'0.5'));
  assert.equal(invalid(quantity,'0'),'');
  assert.equal(invalid(amount,'0.01'),'');
  assert.equal(invalid(amount,'1000000'),'');
});
test('task priority choices are configurable and enforced',()=>{
  for(const v of ['Low','Medium','High'])assert.equal(invalid(field('Priority'),v),'');
  assert.ok(invalid(field('Priority'),'Urgent'));
  const next=architectureCandidate({approved,feedback:'Set Priority choices: Later, Now'}).specification;
  assert.deepEqual(next.sage.entities[0].fields[2].constraints.values,['Later','Now']);
  assert.equal(spec.sage.entities[0].fields[2].default,'Medium');
});
test('search and sorting reject missing or duplicate field IDs',()=>{
  for(const kind of ['search','sort']) {
    reject(r=>settings(r,kind).fields=['records-0-f7'],/Missing field/);
    reject(r=>settings(r,kind).fields=['records-0-f1','records-0-f1']);
  }
});
test('filters and status must have compatible controls',()=>{
  reject(r=>settings(r,'filter').fields=['records-0-f0'],/Filter only/);
  reject(r=>settings(r,'status').field='records-0-f0',/Status/);
  reject(r=>fields(r)[3].required=false,/Status/);
});
test('dashboard requires count, numeric sum and compatible status reference',()=>{
  reject(r=>settings(r,'dashboard').count=false);
  reject(r=>settings(r,'dashboard').sum='records-0-f0');
  reject(r=>settings(r,'dashboard').groupBy='records-0-f2');
  reject(r=>r.capabilities=r.capabilities.filter(c=>c.id!=='status'));
});
test('custom field and query settings flow through both review stages',()=>{
  const next=requirementCandidate({...input,previous:approved,feedback:'Search by Title, Owner'});
  const custom={...field('Owner'),constraints:{type:'text',minLength:3,maxLength:20},error:'Owner needs 3 to 20 characters.'};
  const first=architectureCandidate({approved:next,feedback:'Field: '+JSON.stringify(custom)}).specification;
  const changed=architectureCandidate({approved:next,previous:first,feedback:'Configure: {"dashboard":null,"filter":null,"sort":{"fields":["records-0-f4"]}}'}).specification;
  const entity=changed.sage.entities[0];
  assert.deepEqual(entity.fields[5],custom);
  assert.deepEqual(entity.search,['records-0-f0','records-0-f5']);
  assert.deepEqual(entity.sort,['records-0-f4']);
  assert.deepEqual(entity.filter,[]);
  assert.deepEqual(changed.routes,['records-0']);
  assert.deepEqual(validateApproved(changed,key),changed);
});
test('unrecognized presets, extra features and invalid edits cannot advance',()=>{
  for(const prompt of ['Preset: casino','Preset: tasks with cloud sync','Preset: inventory\nSend email','Registry: {}']){
    const draft=requirementCandidate({...input,prompt});
    assert.ok(draft.unsupported.length);
    assert.throws(()=>architectureCandidate({approved:draft}));
  }
  for(const feedback of ['Add a server','Configure: {"deploy":true}','Filter by Owner','Sort by Unknown']){
    const design=architectureCandidate({approved,feedback});
    assert.ok(design.issues.length);assert.equal(design.specification,undefined);
  }
});
test('inventory R1–R4 preserves the complete registry across rejected edits and optional SKU recovery',()=>{
  const request={...input,prompt:'Preset: inventory'};
  const original=requirementCandidate(request);
  const expected=structuredClone(original.registry);
  assert.equal(expected.capabilities.length,13);
  assert.deepEqual(fields(expected).map(f=>f.name),['Product name','Quantity','Price','Active']);
  const sku={id:'records-0-f4',name:'SKU',required:false,constraints:{type:'text',minLength:1,maxLength:120}};
  const command='Field: '+JSON.stringify(sku);
  let previous=original;
  for(const feedback of [
    'Add an optional text field named SKU to the Products collection. Preserve all existing fields, capabilities, validation rules, search, filtering, sorting, dashboard statistics and browser persistence.',
    'Add field: SKU, text, optional'
  ]) {
    previous=requirementCandidate({...request,previous:JSON.parse(JSON.stringify(previous)),feedback});
    assert.match(previous.unsupported[0],/^Unsupported change/);
    assert.ok(previous.unsupported[0].endsWith(command));
    assert.deepEqual(previous.registry,expected);
    assert.throws(()=>architectureCandidate({approved:previous}),/Invalid approved requirement/);
  }
  const recovered=requirementCandidate({...request,previous,feedback:command});
  assert.deepEqual(recovered.unsupported,[]);
  assert.deepEqual(recovered.ambiguous,[]);
  assert.deepEqual(recovered.capabilities,original.capabilities);
  assert.deepEqual(recovered.functions,original.functions);
  assert.deepEqual(previous.registry,expected);
  fields(expected).push(sku);
  assert.deepEqual(recovered.registry,expected);
  assert.deepEqual(recovered.entity,{...original.entity,fields:fields(expected)});
  const design=architectureCandidate({approved:recovered}).specification;
  assert.deepEqual(validateApproved(design,key).sage.capabilities,expected.capabilities);
  assert.deepEqual(design.sage.entities,[recovered.entity]);
  const last=design.sage.entities[0].fields.at(-1);
  assert.equal(invalid(last,''),'');
  assert.equal(invalid(last,'ABC-123'),'');
  assert.ok(invalid(last,'x'.repeat(121)));
});
test('unsupported edit examples respect existing names and the eight-field limit',()=>{
  let previous=approved;
  for(const name of ['sku','Extra']){
    const issue=architectureCandidate({approved:previous,feedback:'Add field: SKU, text, optional'}).issues[0];
    const feedback=issue.split('Example: ')[1];
    assert.ok(architectureCandidate({approved:previous,feedback}).specification);
    previous=requirementCandidate({...input,previous,feedback:'Add a '+name+' field'});
    assert.deepEqual(previous.unsupported,[]);
  }
  const full=requirementCandidate({...input,previous,feedback:'Add another column'});
  assert.match(full.unsupported[0],/eight field slots/);
  assert.doesNotMatch(full.unsupported[0],/records-0-f8/);
  assert.deepEqual(full.registry,previous.registry);
  assert.deepEqual(requirementCandidate({...input,previous:full,feedback:full.unsupported[0].split('Example: ')[1]}).unsupported,[]);
});
test('custom registry input has no implicit preset dependency',()=>{
  const request=preset('inventory');
  settings(request,'records').name='Supplies';
  const draft=requirementCandidate({...input,prompt:'Registry: '+JSON.stringify(request)});
  assert.equal(architectureCandidate({approved:draft}).specification.collections[0].name,'Supplies');
});
test('approved projection rejects scope, provenance, generator, dependency and capability tampering',()=>{
  assert.throws(()=>validateApproved(spec,randomUUID()));
  for(const change of [s=>s.sage.registryVersion++,s=>s.sage.specificationVersion++,s=>s.sage.generatorVersion='other',
    s=>s.sage.capabilities.pop(),s=>s.sage.provenance.policy='HYBRID',s=>s.dependencies.push('untrusted'),
    s=>s.sage.entities[0].search.pop(),s=>s.sage.entities[0].fields[0].required=false,s=>s.routes.reverse()]){
    const copy=structuredClone(spec);change(copy);
    assert.throws(()=>validateRegistrySpecification(copy,key));
    assert.throws(()=>plan({key,restore:true,previous:copy}));
  }
});
test('historical task drafts and saved releases keep text priority',()=>{
  const old=requirementCandidate({...input,prompt:'Task management dashboard.'});
  const oldSpec=architectureCandidate({approved:old}).specification;
  assert.equal(oldSpec.sage.specificationVersion,1);
  assert.equal(oldSpec.sage.entities[0].fields[2].constraints.type,'text');
  assert.deepEqual(plan({key,previous:oldSpec,restore:true}),oldSpec);
  assert.deepEqual(plan({key,previous:spec,restore:true}),spec);
  assert.throws(()=>plan({key,previous:spec,prompt:'Use green'}));
});

const product=field('Product name','inventory');
const productCommand='Field: {"id":"records-0-f0","name":"Product name","required":true,"constraints":{"type":"text","minLength":1,"maxLength":120,"requireLetter":true}}';
const plainProduct={...product,constraints:{type:'text',minLength:1,maxLength:120}};
const inventory={...input,prompt:'Preset: inventory'};
const historical=requirementCandidate({...inventory,prompt:inventory.prompt+'\nField: '+JSON.stringify(plainProduct)+'\nAdd a SKU field'});
const oldDesign=architectureCandidate({approved:historical}).specification;

test('only the inventory Product name preset opts into the Unicode letter rule',()=>{
  assert.deepEqual(presetNames.flatMap(name=>fields(preset(name)).filter(f=>f.constraints.requireLetter)
    .map(f=>[name,f.name])),[['inventory','Product name']]);
  assert.equal('Field: '+JSON.stringify(product),productCommand);
  const draft=requirementCandidate(inventory);
  const sage=architectureCandidate({approved:draft}).specification.sage;
  assert.deepEqual([sage.specificationVersion,sage.registryVersion,sage.generatorVersion],[2,1,'studio-templates/3']);
  assert.equal(sage.capabilities.length,13);
});
test('letter constraint is a strict boolean restricted to single-line text',()=>{
  for(const value of [true,false])assert.ok(fieldSchema.safeParse({...product,constraints:{...product.constraints,requireLetter:value}}).success);
  for(const value of [null,1,0,'true','false',{},[]])
    assert.equal(fieldSchema.safeParse({...product,constraints:{...product.constraints,requireLetter:value}}).success,false);
  for(const name of ['regex','pattern','script'])
    assert.equal(fieldSchema.safeParse({...product,constraints:{...product.constraints,[name]:'test'}}).success,false);
  const types=new Set();
  for(const f of presetNames.flatMap(name=>fields(preset(name))))if(f.constraints.type!=='text'){
    types.add(f.constraints.type);
    for(const value of [true,false])
      assert.equal(fieldSchema.safeParse({...f,constraints:{...f.constraints,requireLetter:value}}).success,false);
  }
  assert.equal(types.size,8);
});
test('semantic defaults, optional blanks, custom messages and diagnostic order',()=>{
  assert.equal(fieldSchema.safeParse({...product,default:'44'}).success,false);
  assert.ok(fieldSchema.safeParse({...product,default:'商品 44'}).success);
  assert.ok(fieldSchema.safeParse({...plainProduct,default:'44'}).success);
  assert.equal(semanticInvalid({...product,required:false},''),'');
  assert.equal(semanticInvalid({...product,error:'Include letters.'},'123'),'Include letters.');
  for(const value of ['','   '])assert.equal(semanticInvalid(product,value.trim()),'Product name is required.');
  assert.equal(semanticInvalid(product,'4'.repeat(121)),'Product name must contain 1 to 120 characters.');
  assert.equal(semanticInvalid({...product,name:'Label'},'44'),'Label must contain at least one letter.');
});
test('Unicode letter validation permits international product names and mixed codes',()=>{
  for(const value of ['Wireless Mouse','iPhone 17','Samsung S25 Ultra','USB-C Cable','抗菌マウス','चाय २','قلم','é','e\u0301','𐐀 12'])
    assert.equal(semanticInvalid(product,value),'');
  for(const value of ['44','345','123.45','@#$%','１２３','١٢٣','🙂','\u0301'])
    assert.equal(semanticInvalid(product,value),'Product name must contain at least one letter.');
  const sku={...plainProduct,id:'records-0-f4',required:false,name:'SKU'};
  for(const value of ['','44','00123','A-123'])assert.equal(semanticInvalid(sku,value),'');
});
test('historical omission and explicit false preserve unrestricted text and v2 dispatch',()=>{
  assert.equal(oldDesign.sage.generatorVersion,'studio-templates/2');
  assert.deepEqual(oldDesign.sage.entities[0].fields[0],plainProduct);
  assert.equal(invalid(plainProduct,'44'),'');
  const prior=JSON.stringify(oldDesign);
  const disabled={...plainProduct,constraints:{...plainProduct.constraints,requireLetter:false},default:'44'};
  const next=architectureCandidate({approved:historical,previous:oldDesign,feedback:'Field: '+JSON.stringify(disabled)}).specification;
  assert.equal(next.sage.generatorVersion,'studio-templates/2');
  assert.deepEqual(next.sage.entities[0].fields[0],disabled);
  assert.equal(semanticInvalid(disabled,'44'),'');
  assert.equal(JSON.stringify(validateApproved(oldDesign,key)),prior);
  assert.equal(JSON.stringify(plan({key,previous:oldDesign,restore:true})),prior);
});
test('explicit requirement and architecture edits replace f0 and preserve the complete inventory contract',()=>{
  const revised=requirementCandidate({...inventory,previous:historical,feedback:productCommand});
  assert.deepEqual(revised.unsupported,[]);
  const next=architectureCandidate({approved:revised}).specification;
  const viaArch=architectureCandidate({approved:historical,previous:oldDesign,feedback:productCommand}).specification;
  assert.deepEqual(validateApproved(next,key),viaArch);
  const expected=structuredClone(oldDesign.sage.capabilities);
  expected.find(c=>c.id==='forms').config.fields[0]=product;
  assert.equal(expected.length,13);
  assert.deepEqual(next.sage.capabilities,expected);
  assert.deepEqual(next.sage.entities[0].fields,[product,...historical.entity.fields.slice(1)]);
  assert.equal(next.sage.generatorVersion,'studio-templates/3');
  const disabled=architectureCandidate({approved:revised,previous:next,feedback:'Field: '+JSON.stringify(plainProduct)});
  assert.deepEqual(disabled.specification,oldDesign);
});
test('direct approval and restore reject mismatched generator and semantic contracts',()=>{
  const current=architectureCandidate({approved:requirementCandidate(inventory)}).specification;
  for(const [original,wrong] of [[oldDesign,'studio-templates/3'],[current,'studio-templates/2'],[current,'studio-templates/1']]){
    const altered=structuredClone(original);
    altered.sage.generatorVersion=wrong;
    assert.throws(()=>validateApproved(altered,key));
    assert.throws(()=>plan({key,previous:altered,restore:true}));
  }
  const mismatched=JSON.parse(JSON.stringify(current));
  delete mismatched.sage.entities[0].fields[0].constraints.requireLetter;
  assert.throws(()=>validateApproved(mismatched,key));
});
test('storage revalidates semantic rows on save and load even outside the editor',async t=>{
  // Resolve the same imports as a generated v3 bundle without creating files.
  const {sage}=architectureCandidate({approved:requirementCandidate(inventory)}).specification;
  const template=new URL('../studio/templates/registry-storage.ts',import.meta.url);
  const imports=new Map([
    ['./fields',new URL('fields-v3.ts',template).href],
    ['./logic',new URL('logic.ts',template).href],
    ['./model.json','data:text/javascript,'+encodeURIComponent('export default '+JSON.stringify({key,sage,layout:'fixture'}))]
  ]);
  const hooks=registerHooks({resolve(id,context,next){
    if(context.parentURL===template.href && imports.has(id))return {url:imports.get(id),shortCircuit:true};
    return next(id,context);
  }});
  t.after(()=>hooks.deregister());
  const original=Object.getOwnPropertyDescriptor(globalThis,'localStorage');
  const records=new Map();
  Object.defineProperty(globalThis,'localStorage',{configurable:true,value:{
    setItem:(k,v)=>records.set(k,v),getItem:k=>records.get(k)
  }});
  t.after(()=>{
    if(original)Object.defineProperty(globalThis,'localStorage',original);
    else delete globalThis.localStorage;
  });
  const {load,save}=await import(template.href);
  const data=load();
  const good={id:'1',values:['Wireless Mouse','1','20','true']};
  const bad={id:'2',values:['44','2','30','false']};
  data.lists['records-0']=[good];
  save(data);
  data.lists['records-0'].push(bad);
  assert.throws(()=>save(data),/Invalid record/);
  assert.deepEqual(load().lists['records-0'],[good]);
  const storageKey='studio:registry:1:'+key+':fixture';
  const mixed=JSON.stringify([good,bad]);
  records.set(storageKey,mixed);
  assert.deepEqual(load().lists,{});
  assert.equal(records.get(storageKey),mixed);
});
