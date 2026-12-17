import assert from 'node:assert/strict';

// Explicit oracles independent of the registry defaults.
const cases={
  tasks:{values:{Title:'Zeta',Description:'First\nSecond',Priority:'High',Status:'To do','Due Date':'2026-12-22',Owner:'Riley'},
    filter:'Status',value:'Done',other:'To do',sort:'Title',lookup:'Riley',summary:'Done',total:'1'},
  inventory:{values:{'Product name':'Zeta',Quantity:'12',Price:'12.95',Active:'true'},
    filter:'Active',value:'true',other:'false',sort:'Quantity',second:'2',summary:'Total Quantity',total:'12'},
  expenses:{values:{Description:'Zeta',Amount:'32.50',Date:'2026-12-15',Category:'Travel'},
    filter:'Category',value:'Travel',other:'Food',sort:'Amount',second:'5.25',summary:'Total Amount',total:'32.50'},
  library:{values:{Title:'Zeta',Author:'Morgan',ISBN:'123',Status:'On loan'},
    filter:'Status',value:'On loan',other:'Available',sort:'Title',summary:'On loan',total:'1'},
  students:{values:{'Student name':'Zeta',Course:'Algebra',Status:'Enrolled'},
    filter:'Status',value:'Enrolled',other:'Graduated',sort:'Student name',summary:'Enrolled',total:'1'},
  contacts:{values:{Name:'Zeta',Email:'person@example.test',Phone:'+1 212 555 0100',Notes:'First\nSecond',Favorite:'true'},
    filter:'Favorite',value:'true',other:'false',sort:'Name'},
  employees:{values:{'Employee name':'Zeta',Department:'Engineering',Status:'On leave'},
    filter:'Status',value:'On leave',other:'Active',sort:'Employee name',summary:'On leave',total:'1'}
};

async function exercise(page,name,c,pass) {
  const app=page.frameLocator('iframe[data-candidate-path]');
  const control=label=>app.getByLabel(label,{exact:true});
  const press=label=>app.getByRole('button',{name:label,exact:true}).press('Enter');
  const cards=app.locator('article');
  const card=title=>cards.filter({hasText:title});
  const first=Object.keys(c.values)[0];
  const save=async values=>{
    for(const [label,value] of Object.entries(values)) {
      const el=control(label);
      if(await el.evaluate(node=>node.tagName)==='SELECT')await el.selectOption(value);
      else await el.fill(value);
    }
    await press('Add record');
    await card(values[first]).waitFor();
  };
  await control(first).waitFor();
  await press('Add record');
  await app.getByRole('alert').first().waitFor();
  assert.equal(await cards.count(),0);
  if(name==='tasks') {
    assert.deepEqual(await control('Priority').locator('option').allTextContents(),['Choose…','Low','Medium','High']);
    assert.equal(await control('Priority').inputValue(),'Medium');
    assert.equal(await control('Due Date').getAttribute('type'),'date');
    assert.equal(await control('Owner').getAttribute('type'),'text');
    assert.equal(await control('Description').evaluate(node=>node.tagName),'TEXTAREA');
    assert.equal(await control('Owner').getAttribute('maxlength'),'20');
    await control('Owner').fill('A');await press('Add record');
    await app.getByText('Enter 3 to 20 characters for Owner.',{exact:true}).waitFor();
    assert.equal(await cards.count(),0);
    pass('A custom field definition enforces the approved length bound and validation message');
    assert.deepEqual(await control('Status').locator('option').allTextContents(),['Choose…','To do','In progress','Done']);
  }
  if(name==='inventory') {
    assert.equal(await control('SKU').getAttribute('required'),null);
    assert.equal(await control('SKU').getAttribute('type'),'text');
    assert.equal(await control('SKU').getAttribute('maxlength'),'120');
    await control(first).fill('Invalid');
    await control('Quantity').fill('1.5');await control('Price').fill('-1');
    await press('Add record');
    await app.getByText(/Quantity must be a whole number/).waitFor();
    await app.getByText(/Price must be between/).waitFor();
    assert.equal(await cards.count(),0);
    await control('Quantity').fill('1');await control('Price').fill('2');
    for(const value of ['44','345','123.45','@#$%','１２３','١٢٣','🙂']) {
      await control(first).fill(value);
      await press('Add record');
      await app.getByText('Product name must contain at least one letter.',{exact:true}).waitFor();
      assert.equal(await cards.count(),0);
    }
    await press('Overview');
    await app.getByRole('heading',{name:'Overview',exact:true}).waitFor();
    assert.equal(await cards.first().locator('h2').innerText(),'0');
    await press('Products');
    pass('Inventory rejects numbers, punctuation and emoji with the letter diagnostic and zero dashboard count');
    await save({...c.values,[first]:'抗菌マウス 17',SKU:'00123'});
    await page.reload();
    const international=card('抗菌マウス 17');
    await international.waitFor();
    assert.match(await international.innerText(),/SKU · 00123/);
    await international.getByText('Delete',{exact:true}).press('Enter');
    await press('Confirm delete');
    await international.waitFor({state:'detached'});
    pass('International product name and numeric SKU with leading zeros survive reload');
  }
  if(name==='library') {
    assert.deepEqual(await control('Status filter').locator('option').allTextContents(),['All','Available','On loan','Missing']);
    pass('Library filter reflects custom status choices');
  }
  if(name==='expenses') {
    await control('Amount').fill('0');await press('Add record');
    await app.getByText(/Amount must be between/).waitFor();
    assert.deepEqual(await control('Category').locator('option').allTextContents(),['Choose…','Food','Travel','Housing','Other']);
  }
  if(name==='contacts') {
    await control(first).fill('Invalid');await control('Email').fill('bad');await control('Phone').fill('x');
    await press('Add record');
    await app.getByText(/valid email address/).waitFor();await app.getByText(/7 to 15 digits/).waitFor();
    assert.equal(await cards.count(),0);
  }
  await save(c.values);
  if(name==='tasks')await control('Move Zeta').selectOption('Done');
  await save({...c.values,[first]:'Alpha',[c.filter]:c.other,...(c.second?{[c.sort]:c.second}:{}),...(name==='tasks'?{Owner:'Casey'}:{})});
  pass(name+' — required fields and typed controls validated, two records created');
  if(name==='tasks') {
    await control('Search').fill('First');
    assert.equal(await cards.count(),0);
    pass('Architecture search excludes Description while retaining Owner');
  }
  await control('Search').fill(c.lookup??'Zeta');
  assert.equal(await cards.count(),1);assert.equal(await card('Zeta').count(),1);
  await control('Search').fill('');
  await control(c.filter+' filter').selectOption(c.value);
  assert.equal(await cards.count(),1);assert.equal(await card('Zeta').count(),1);
  await control(c.filter+' filter').selectOption('');
  await control('Sort by').selectOption({label:c.sort});
  assert.equal(await cards.first().locator('h3').innerText(),'Alpha');
  await press('Ascending');
  assert.equal(await cards.first().locator('h3').innerText(),'Zeta');
  pass(name+' — configured search, filtering and bidirectional sorting');
  await card('Zeta').getByText('Edit',{exact:true}).press('Enter');
  if(name==='inventory'){
    assert.equal(await control('SKU').inputValue(),'');
    await control(first).fill('345');
    await press('Save changes');
    await app.getByText('Product name must contain at least one letter.',{exact:true}).waitFor();
    assert.equal(await card('Zeta').count(),1);
    await page.reload();await card('Zeta').waitFor();
    assert.equal(await cards.count(),2);
    await card('Zeta').getByText('Edit',{exact:true}).press('Enter');
    assert.equal(await control(first).inputValue(),'Zeta');
    await control(first).fill('44');
    await press('Save changes');
    await app.getByText('Product name must contain at least one letter.',{exact:true}).waitFor();
    await control('SKU').fill('ABC-123');
    pass('Invalid Product name edits preserve the prior stored record and can be corrected');
  }
  await control(first).fill('Updated');
  await press('Save changes');await card('Updated').waitFor();
  await card('Alpha').getByText('Delete',{exact:true}).press('Enter');
  await press('Confirm delete');await card('Alpha').waitFor({state:'detached'});
  await page.reload();await card('Updated').waitFor();
  assert.equal(await cards.count(),1);
  if(name==='inventory'){
    assert.match(await card('Updated').innerText(),/SKU · ABC-123/);
    pass('Inventory accepts an empty optional SKU and persists an edited text value across reload');
  }
  if(name==='tasks'){
    assert.equal(await control('Move Updated').inputValue(),'Done');
    assert.match(await card('Updated').innerText(),/Owner · Riley/);
    assert.match(await card('Updated').innerText(),/Due Date · 2026-12-22/);
  }
  await press('Overview');
  await app.getByRole('heading',{name:'Overview',exact:true}).waitFor();
  assert.equal(await cards.first().locator('h2').innerText(),'1');
  if(c.summary)assert.equal(await cards.filter({hasText:c.summary}).locator('h2').innerText(),c.total);
  pass(name+' — edit, confirmed delete, persistence and configured dashboard');
}

// Reproduce a pending, unflagged v2 inventory in a disposable workspace.
// The complete unflagged definition represents the old contract even after preset changes.
async function verifyReopening({json,post,decision,revision,details,stage,pass,until,sha,selectWorkspace,open,close},approve) {
  const plain={id:'records-0-f0',name:'Product name',required:true,constraints:{type:'text',minLength:1,maxLength:120}};
  const enabled={...plain,constraints:{...plain.constraints,requireLetter:true}};
  const prompt='Preset: inventory\nField: '+JSON.stringify(plain);
  const project=await json('/projects',{body:{name:'Historical inventory fixture',description:prompt,studio:true}});
  const base='/projects/'+project.id+'/builds';
  const build=await json(base+'/reviews',{body:{prompt,policy:'NATIVE'}});
  selectWorkspace(project.id,build);
  const change=async feedback=>{
    const req=await stage('REQUIREMENT');
    assert.ok((await post('changes',decision(req,{feedback}))).ok);
    return until(async()=>{const h=await stage('REQUIREMENT');return h.number===req.number+1&&h;},'inventory change');
  };
  await change('Add field: SKU, text, optional');
  const original=await change('Field: {"id":"records-0-f4","name":"SKU","required":false,"constraints":{"type":"text","minLength":1,"maxLength":120}}');
  assert.equal(original.number,3);
  const draft=(await revision(original)).requirements;
  assert.deepEqual(draft.entity.fields[0],plain);
  await approve(original);
  const arch=await stage('ARCHITECTURE');
  await approve(arch);
  const front=await stage('FRONTEND'),old=await revision(front);
  const model=candidate=>JSON.parse(candidate.source['src/model.json']);
  assert.equal(model(old).sage.generatorVersion,'studio-templates/2');
  const storageKey=candidate=>'studio:registry:1:'+project.id+':'+model(candidate).layout;
  const scope=row=>'solaraith.candidate.v1:'+project.id+':'+row.id;
  const page=await open();
  const snapshot=row=>page.evaluate(key=>localStorage.getItem(key),scope(row));
  const app=page.frameLocator('iframe[data-candidate-path]');
  const input=name=>app.getByLabel(name,{exact:true});
  const create=async name=>{
    await input('Product name').fill(name);
    await input('Quantity').fill('1');await input('Price').fill('2');
    await app.getByRole('button',{name:'Add record'}).press('Enter');
    await app.getByRole('heading',{name,exact:true}).waitFor();
  };
  await create('44');
  const before=await until(()=>snapshot(front),'old storage');
  assert.equal(JSON.parse(before)[0][0],storageKey(old));
  const panel=page.getByRole('region',{name:'Stage review'});
  await panel.locator('.review-stages button').first().click();
  await panel.getByText(/Native deterministic revisions/).click();
  await panel.getByRole('button',{name:'Insert field with letter rule'}).click();
  assert.equal(await panel.getByLabel('Stage feedback').inputValue(),'Field: '+JSON.stringify(enabled));
  await panel.getByRole('button',{name:'Review reopen impact'}).click();
  const impact=panel.getByRole('group',{name:'Reopen confirmation'});
  assert.match(await impact.innerText(),/architecture r1.*frontend r1/i);
  await impact.getByRole('button',{name:'Confirm reopening'}).click();
  const updated=await stage('REQUIREMENT');
  assert.equal(updated.number,4);
  const summary='Product name · records-0-f0 · text · required · 1–120 characters · must contain at least one letter';
  await panel.getByLabel('Native specification').getByText(summary,{exact:true}).waitFor();
  const historical=(await details()).history;
  for(const prior of [original,arch,front])assert.equal(historical.find(r=>r.id===prior.id).current,false);
  assert.equal((await post('approve',decision(front))).status,409);
  const expected=structuredClone(draft.registry);
  assert.equal(expected.capabilities.length,13);
  expected.capabilities.find(c=>c.id==='forms').config.fields[0]=enabled;
  assert.deepEqual((await revision(updated)).requirements.registry,expected);
  pass('Explicit Requirement R3 reopening supersedes prior Architecture and Frontend while preserving the 13 capabilities');
  await approve(updated);
  const revised=await stage('ARCHITECTURE');
  await page.reload();
  await panel.getByLabel('Native specification').getByText(summary,{exact:true}).waitFor();
  const design=await revision(revised);
  assert.equal(design.requirementRef.id,updated.id);
  assert.notEqual(design.specificationHash,old.specificationHash);
  assert.equal(design.specificationHash,sha(JSON.stringify(design.specification)));
  assert.deepEqual(design.specification.sage.capabilities,expected.capabilities);
  await approve(revised);
  const next=await stage('FRONTEND'),current=await revision(next);
  assert.equal(current.specificationHash,design.specificationHash);
  assert.equal(model(current).sage.generatorVersion,'studio-templates/3');
  assert.notEqual(storageKey(old),storageKey(current));
  assert.notEqual(scope(front),scope(next));
  pass('Both summaries show the approved letter rule and v3 compilation changes the specification and layout digests');
  await page.reload();await input('Product name').waitFor();
  assert.equal(await app.locator('article').count(),0);
  assert.equal(await snapshot(next),null);
  await create('iPhone 17');
  const fresh=await until(()=>snapshot(next),'new storage');
  const [[key,value]]=JSON.parse(fresh);
  assert.equal(key,storageKey(current));
  assert.equal(await snapshot(front),before);
  pass('Distinct revision and layout keys preserve the original numeric product without migrating it');
  // Inject a mixed collection into this synthetic preview snapshot only.
  const rows=JSON.parse(value);
  rows.push({...rows[0],id:'bad-record',values:['44',...rows[0].values.slice(1)]});
  const mixed=JSON.stringify([...JSON.parse(before),[key,JSON.stringify(rows)]]);
  await page.evaluate(([k,v])=>localStorage.setItem(k,v),[scope(next),mixed]);
  await page.reload();await input('Product name').waitFor();
  assert.equal(await app.locator('article').count(),0);
  assert.equal(await snapshot(next),mixed);
  assert.equal(await snapshot(front),before);
  pass('A persisted row without a letter invalidates the whole collection on load without rewriting either snapshot');
  await close();
}

export async function verifyRegistry(context) {
  const {json,request,post,decision,revision,details,stage,pass,until,sha,selectWorkspace,open,close}=context;
  const results={};
  const approve=async row=>{
    const res=await post('approve',decision(row));
    assert.ok(res.ok,row.stage+' HTTP '+res.status);
  };
  await verifyReopening(context,approve);
  for(const [name,c] of Object.entries(cases)) {
    let prompt='Preset: '+name;
    if(name==='tasks')prompt+='\nField: '+JSON.stringify({id:'records-0-f5',name:'Owner',required:false,
      constraints:{type:'text',minLength:3,maxLength:20},error:'Enter 3 to 20 characters for Owner.'});
    if(name==='library')prompt+='\nSet Status choices: Available, On loan, Missing';
    const project=await json('/projects',{body:{name:'Registry '+name,description:prompt,studio:true}});
    const base='/projects/'+project.id+'/builds';
    const build=await json(base+'/reviews',{body:{prompt: name==='tasks'?prompt+'\nFilter by Title':prompt,policy:'NATIVE'}});
    assert.equal(build.authorizationRequired,false);
    selectWorkspace(project.id,build);
    let req=await stage('REQUIREMENT');
    if(name==='inventory'){
      const original=(await revision(req)).requirements;
      assert.equal(original.entity.fields[0].constraints.requireLetter,true);
      const page=await open();
      const panel=page.getByRole('region',{name:'Stage review'});
      const feedback=panel.getByLabel('Stage feedback');
      const approveButton=panel.getByRole('button',{name:'Approve & Continue'});
      const requestChange=async number=>{
        await panel.getByRole('button',{name:'Request Changes'}).click();
        req=await until(async()=>{const h=await stage('REQUIREMENT');return h.number===number&&h;},'inventory R'+number);
        await panel.getByRole('heading',{name:new RegExp('^requirement · revision '+number+'$','i')}).waitFor();
        await panel.getByLabel('Native specification').waitFor();
        return (await revision(req)).requirements;
      };
      await panel.getByText(/Native deterministic revisions/).click();
      await panel.getByRole('button',{name:'Insert required field'}).click();
      assert.equal(await feedback.inputValue(),'Field: {"id":"records-0-f4","name":"Reference","required":true,"constraints":{"type":"text","minLength":1,"maxLength":120}}');
      assert.ok(await panel.getByRole('button',{name:'Insert optional field'}).isDisabled());
      assert.ok(await approveButton.isDisabled());
      assert.equal((await details()).history.length,1);
      pass('Requirement examples insert into empty feedback without overwriting, submitting or approving');
      for(const [number,text] of [
        [2,'Add an optional text field named SKU to the Products collection. Preserve all existing fields, capabilities, validation rules, search, filtering, sorting, dashboard statistics and browser persistence.'],
        [3,'Add field: SKU, text, optional']
      ]){
        await feedback.fill(text);
        const rejected=await requestChange(number);
        assert.deepEqual(rejected.registry,original.registry);
        assert.match(await panel.getByRole('alert').innerText(),/Unsupported change.*Field: .*records-0-f4/);
        assert.ok(await approveButton.isDisabled());
        assert.equal((await post('approve',decision(req))).status,409);
        pass('Inventory R'+number+' preserves configuration and blocks approval in Chrome and API');
      }
      const insert=panel.getByRole('button',{name:'Insert optional field'});
      if(!await insert.isVisible())await panel.getByText(/Native deterministic revisions/).click();
      await insert.click();
      const sku={id:'records-0-f4',name:'SKU',required:false,constraints:{type:'text',minLength:1,maxLength:120}};
      assert.equal(await feedback.inputValue(),'Field: '+JSON.stringify(sku));
      const recovered=await requestChange(4);
      assert.deepEqual(recovered.unsupported,[]);
      assert.deepEqual(recovered.ambiguous,[]);
      const expected=structuredClone(original.registry);
      assert.equal(expected.capabilities.length,13);
      expected.capabilities.find(c=>c.id==='forms').config.fields.push(sku);
      assert.deepEqual(recovered.registry,expected);
      assert.deepEqual(recovered.entity.fields,[...original.entity.fields,sku]);
      assert.ok(await approveButton.isEnabled());
      assert.equal((await details()).history.length,4);
      await close();
      pass('Inventory R4 recovers with the suggested optional SKU and retains all 13 capabilities');
    }
    if(name==='tasks'){
      assert.match((await revision(req)).requirements.unsupported.join(' '),/Filter only/);
      assert.equal((await post('approve',decision(req))).status,409);
      assert.ok((await post('changes',decision(req,{feedback:'Replace requirements: '+prompt}))).ok);
      req=await until(async()=>{const h=await stage('REQUIREMENT');return h.number===2&&h;},'corrected request');
      pass('An incompatible filter blocks approval until an explicit Requirement revision');
    }
    const draft=(await revision(req)).requirements;
    assert.equal(draft.registry.registryVersion,1);
    assert.equal((await details()).history.filter(r=>r.current).length,1);
    await approve(req);
    let arch=await stage('ARCHITECTURE');
    if(name==='inventory'){
      const specification=(await revision(arch)).specification;
      assert.equal(specification.sage.generatorVersion,'studio-templates/3');
      assert.deepEqual(specification.sage.capabilities,draft.registry.capabilities);
      assert.deepEqual(specification.sage.entities,[draft.entity]);
      const page=await open();
      await page.getByText(/Native deterministic revisions/).click();
      await page.getByRole('button',{name:'Insert optional field'}).click();
      const next=JSON.parse((await page.getByLabel('Stage feedback').inputValue()).slice('Field: '.length));
      assert.equal(next.id,'records-0-f5');
      assert.notEqual(next.name,'SKU');
      await close();
      pass('Architecture preserves recovered inventory and suggests the next available field ID and name');
    }
    if(name==='tasks') {
      const page=await open();
      const panel=page.locator('[aria-label="Native specification"]');
      await panel.getByText(/Registry v1/).waitFor();
      assert.match(await panel.innerText(),/Low \/ Medium \/ High/);
      await close();
      assert.ok((await post('changes',decision(arch,{feedback:'Search by Title, Owner'}))).ok);
      arch=await until(async()=>{const h=await stage('ARCHITECTURE');return h.number===2&&h;},'edited architecture');
      assert.deepEqual((await revision(arch)).specification.sage.entities[0].search,['records-0-f0','records-0-f5']);
      assert.ok(!(await details()).history.some(r=>r.stage==='FRONTEND'));
      pass('Registry summary visible in Chrome and Architecture R2 changes searchable fields before compilation');
    }
    const design=await revision(arch);
    assert.deepEqual(design.requirementRef,{id:req.id,digest:req.digest});
    assert.equal(design.specificationHash,sha(JSON.stringify(design.specification)));
    await approve(arch);
    const front=await stage('FRONTEND'),candidate=await revision(front);
    assert.deepEqual(candidate.architectureRef,{id:arch.id,digest:arch.digest});
    assert.equal(candidate.specificationHash,design.specificationHash);
    assert.deepEqual(JSON.parse(candidate.source['src/model.json']).sage,design.specification.sage);
    await exercise(await open(),name,c,pass);
    await close();
    await approve(front);
    for(const step of ['BACKEND','DATABASE','TESTING','CODE_REVIEW','DEVOPS']){
      const row=await stage(step);
      if(step==='TESTING')assert.equal((await revision(row)).checks.browser,'PASSED');
      if(step==='CODE_REVIEW')assert.ok((await revision(row)).review.verifiedModelProperties.includes('sage'));
      await approve(row);
    }
    const release=(await json(base)).find(r=>r.number===1);
    assert.deepEqual(JSON.parse(release.specification),design.specification);
    assert.equal((await details()).history.filter(r=>r.current&&r.state==='APPROVED').length,8);
    const zip=await request(base+'/'+release.id+'/zip');
    assert.ok(zip.ok);
    const zipSha=sha(Buffer.from(await zip.arrayBuffer()));
    assert.equal(zipSha,(await revision(await stage('DEVOPS','APPROVED'))).delivery.archiveHash);
    results[name]={specificationHash:design.specificationHash,zipSha,approvedStages:8};
    pass(name+' — exact specification, Testing browser validation, eight approvals and ZIP digest');
    if(name==='tasks'||name==='inventory') {
      const restored=await json(base,{body:{mode:'RULES',parent:release.id,restore:release.id}});
      const saved=await until(async()=>{
        const r=(await json(base)).find(row=>row.id===restored.id);
        return r?.finished&&r;
      },'restored registry release');
      assert.equal(saved.status,'COMPLETED');
      assert.deepEqual(JSON.parse(saved.specification),design.specification);
      assert.deepEqual(await json(base+'/'+saved.id+'/source'),candidate.source);
      assert.equal(sha(Buffer.from(await (await request(base+'/'+saved.id+'/zip')).arrayBuffer())),zipSha);
      pass(name==='tasks'?'Registry restore preserves specification, source and ZIP':
        'Semantic v3 inventory restore preserves approved specification, source and ZIP');
    }
  }
  return results;
}
