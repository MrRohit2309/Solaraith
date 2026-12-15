import test from 'node:test';
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {requirementCandidate,architectureCandidate,validateApproved} from '../studio/native-review.mjs';
import {plan} from '../studio/spec.mjs';

const key=randomUUID();
const input={key,name:'Example',prompt:'Task management dashboard with search and filtering. No backend API or external database.'};
const requirements=requirementCandidate(input);
const approved=requirementCandidate({...input,previous:requirements,feedback:'Add a Due Date field'});
const previous=architectureCandidate({approved}).specification;
const revised=architectureCandidate({approved,previous,feedback:'Add an Owner field'}).specification;

test('task requirement IDs survive additive changes and drafts remain independent',()=>{
  assert.deepEqual(requirements.unsupported,[]);
  assert.equal(requirements.entity.fields.length,4);
  assert.equal(approved.entity.fields.at(-1),'Due Date');
  for(const f of requirements.functions)assert.deepEqual(approved.functions.find(g=>g.id===f.id),f);
  assert.deepEqual(approved.operations,['create','read','update','delete']);
});
test('architecture reads only approved data and binds controls to stable slots',()=>{
  assert.deepEqual(architectureCandidate({approved,prompt:'Sell products instead'}).specification,previous);
  const entity=revised.sage.entities[0];
  assert.deepEqual(entity.fields.slice(0,-1),previous.sage.entities[0].fields);
  assert.equal(entity.fields.at(-1).name,'Owner');
  assert.equal(entity.fields[4].constraints.type,'date');
  assert.deepEqual(entity.filter,['records-0-f3']);
  assert.deepEqual(entity.sort,['records-0-f0']);
  assert.deepEqual(entity.search,entity.fields.map(f=>f.id));
  assert.deepEqual(revised.sage.relationships,[]);
  assert.equal(revised.storage,'localStorage/v1');
  assert.deepEqual(plan({key,previous:revised,restore:true}),revised);
});
test('another collection uses actual quantity constraints and explicit status choices',()=>{
  const req=requirementCandidate({...input,prompt:'Track samples with name, quantity and status.'});
  const {specification}=architectureCandidate({approved:req,feedback:'Use sidebar'});
  assert.equal(specification.navigation,'sidebar');
  const {fields,name}=specification.sage.entities[0];
  assert.equal(name,'Samples');
  assert.equal(fields[1].constraints.step,1);
  assert.equal(fields[2].constraints.type,'choice');
});
test('unresolved requests cannot advance until replaced with supported requirements',()=>{
  for(const prompt of ['Manage tasks with payments.','Manage tasks and user login.','Task reminders.','Maybe a task list.','Build something.','Tasks filtered by priority.']){
    const req=requirementCandidate({...input,prompt});
    assert.ok(req.unsupported.length+req.ambiguous.length>0,prompt);
    assert.throws(()=>architectureCandidate({approved:req}));
    const corrected=requirementCandidate({...input,previous:req,feedback:'Replace requirements: Task list.'});
    assert.ok(architectureCandidate({approved:corrected}).specification);
  }
});
test('unsupported or ambiguous edits never produce an unchanged success',()=>{
  for(const feedback of ['Use Stripe payments','Add an Owner field','Build a new mobile app']){
    const result=architectureCandidate({approved,previous:revised,feedback});
    assert.ok(result.issues.length>0);
    assert.equal(result.specification,undefined);
  }
});
test('wrong scope, missing contracts, altered controls, operations and routes fail validation',()=>{
  assert.throws(()=>validateApproved(revised,randomUUID()));
  for(const mutate of [
    s=>delete s.sage, s=>s.sage.specificationVersion++,s=>s.sage.generatorVersion='unknown',
    s=>s.sage.provenance.policy='ADVANCED',s=>s.sage.provenance.planning='ollama',
    s=>s.sage.entities[0].operations.pop(),s=>s.collections[0].fields.reverse(),
    s=>s.sage.entities[0].fields[0].constraints.maxLength++,s=>s.routes.reverse(),
    s=>s.sage.unsupported.push('authentication'),s=>s.dependencies.push('unknown'),s=>s.source='arbitrary'
  ]) {
    const copy=structuredClone(revised);mutate(copy);
    assert.throws(()=>validateApproved(copy,key));
  }
});
test('unknown task terms and unsupported sort behavior require clarification',()=>{
  for(const prompt of ['Manage tasks with holograms.','Task dashboard with sorting by priority.','Filter tasks by priority.','Task list with filtering by status and priority.']) {
    const draft=requirementCandidate({...input,prompt});
    assert.ok(draft.ambiguous.length || draft.unsupported.length);
    assert.throws(()=>architectureCandidate({approved:draft}));
  }
});
test('architecture cannot reuse an incompatible same-project draft or drop approved fields',()=>{
  const incompatible=architectureCandidate({approved:requirements}).specification;
  assert.throws(()=>architectureCandidate({approved,previous:incompatible,feedback:'Use green'}));
  const invalid=structuredClone(approved);
  invalid.functions.pop();
  assert.throws(()=>architectureCandidate({approved:invalid}));
  const {specification,capabilities}=architectureCandidate({approved,previous,feedback:'Use green'});
  assert.deepEqual(capabilities,approved.capabilities);
  assert.equal(specification.theme,'green');
  assert.deepEqual(specification.collections,previous.collections);
});
test('inferred lists and unparsed feature clauses require explicit clarification',()=>{
  for(const prompt of ['Inventory with statistical forecasting.','Track samples with name and status. Add facial recognition.',
    'Track samples with name and enable forecasting.']) {
    const draft=requirementCandidate({...input,prompt});
    assert.ok(draft.ambiguous.length);
    assert.throws(()=>architectureCandidate({approved:draft}));
  }
  assert.ok(architectureCandidate({approved,feedback:'Add a Due Date and Owner field'}).issues.length);
});
