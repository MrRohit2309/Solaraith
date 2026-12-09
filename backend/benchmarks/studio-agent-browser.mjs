// Explicitly isolated test. No credentials or provider endpoints are received from the operator.
import {chromium} from 'playwright-core';
import assert from 'node:assert/strict';
import {randomUUID,createHash} from 'node:crypto';
import {execFileSync} from 'node:child_process';
import {mkdirSync,writeFileSync} from 'node:fs';
import {once} from 'node:events';
import {mock,calls,sample} from './studio-agent.mock.mjs';

const out=process.argv[2],origin='http://127.0.0.1:15182',api='http://127.0.0.1:18092/api';
assert.ok(out?.startsWith('/private/tmp/') && process.env.SOLARAITH_MOCK_INFERENCE==='true');
mkdirSync(out,{recursive:true,mode:0o700});
mock.listen(19145,'127.0.0.1');
await once(mock,'listening');
const browser=await chromium.launch({channel:'chrome',headless:true,chromiumSandbox:true});
try {
  const page=await browser.newPage({viewport:{width:1500,height:1050},acceptDownloads:true});
  page.setDefaultTimeout(9000);
  const errors=[];
  page.on('pageerror',e=>errors.push(e.name));
  const name='mock'+randomUUID().slice(0,8);
  const registered=await fetch(api+'/auth/register',{method:'POST',headers:{'Content-Type':'application/json'},
    body:JSON.stringify({username:name,email:name+'@example.test',password:randomUUID()})});
  const {token}=await registered.json();
  assert.ok(token);
  async function call(path,body,expected) {
    const response=await fetch(api+path,{method:body?'POST':'GET',headers:{'Content-Type':'application/json',Authorization:'Bearer '+token},
      body:body?JSON.stringify(body):undefined});
    if(expected) {assert.equal(response.status,expected);return;}
    assert.ok(response.ok,path+' '+response.status);
    return path.endsWith('/zip')?Buffer.from(await response.arrayBuffer()):response.json();
  }
  const shot=async file=>page.screenshot({path:out+'/'+file+'.png',fullPage:true});
  const click=async name=>page.getByRole('button',{name,exact:true}).first().click();
  await page.goto(origin+'/login');
  await page.evaluate(t=>sessionStorage.setItem('solaraith_token',t),token);
  await page.goto(origin+'/dashboard');
  await page.locator('a[href="/dashboard/new"]').first().waitFor({state:'attached'});
  await shot('01-dashboard');
  await page.goto(origin+'/dashboard/new');
  assert.equal(await page.locator('#new-project-workflow-mode').inputValue(),'AGENTS');
  await shot('02-mode');
  await page.getByPlaceholder('e.g. Internship Management System').fill('ReadFlow');
  await page.locator('textarea').first().fill('Create ReadFlow, a responsive cream, navy and gold reading dashboard. Start with six books, search title or author, filter and update reading status, add and remove books, show statistics, persist in localStorage.');
  await shot('03-request');
  await click('Build application');
  const consent=page.getByRole('group',{name:'Remote AI authorization'});
  await consent.waitFor();
  const project=await page.evaluate(()=>sessionStorage.getItem('solaraith_selected_project_id'));
  const path='/projects/'+project+'/builds';
  const [prepared]=await call(path);
  assert.equal(prepared.status,'PREPARED');
  assert.ok(prepared.generator.startsWith('Mock inference'));
  const tasks=()=>call('/projects/'+project+'/workflows/'+prepared.workflowRunId+'/tasks');
  assert.equal((await tasks()).filter(t=>t.status==='WAITING').length,8);
  assert.equal(calls.length,0);
  assert.ok(await consent.locator('button').isDisabled());
  await shot('04-consent');
  await consent.getByRole('checkbox').check();
  await consent.locator('button').click();
  await page.locator('.team [data-state=RUNNING]').first().waitFor();
  await shot('05-workflow');
  async function finished(id){
    for(let i=0;i<180;i++){
      const row=(await call(path)).find(b=>b.id===id);
      if(row?.finished)return row;
      await new Promise(r=>setTimeout(r,350));
    }
    throw Error('Workflow deadline');
  }
  const version=await finished(prepared.id);
  console.log('Initial release',version.status,version.summary,calls);
  assert.equal(version.status,'COMPLETED');
  assert.deepEqual(calls,['requirements','architecture','source','review']);
  assert.equal(version.attempts,4);
  const stages=await tasks();
  assert.equal(stages.filter(t=>t.status==='COMPLETED').length,6);
  assert.deepEqual(stages.filter(t=>t.status==='DEFERRED'&&t.outcomeReason==='BROWSER_ONLY').map(t=>t.stage).sort(),['BACKEND','DATABASE']);
  await page.locator('.team [data-state=COMPLETED]').first().waitFor();
  await page.locator('.team summary').nth(2).click();
  await shot('06-details');
  await page.locator('.team summary').nth(2).click();
  const frame=page.frameLocator('iframe[title="Generated website preview"]');
  const count=async n=>assert.equal(await frame.locator('article').count(),n);
  await frame.getByText('ReadFlow',{exact:true}).waitFor();
  await shot('07-completed');
  for(const [label,width] of [['Desktop',1000],['Tablet',768],['Mobile',390]]){
    await click(label);
    await page.waitForFunction(max=>document.querySelector('iframe').clientWidth<=max,label==='Desktop'?1600:width);
    assert.ok(await frame.locator('body').evaluate(el=>el.scrollWidth<=el.clientWidth));
    await page.locator('iframe').screenshot({path:out+'/08-'+label+'.png'});
  }
  await click('Desktop');
  await count(6);
  const search=frame.getByLabel('Search');
  for(const term of ['Dune','Austen']){await search.fill(term);await count(1)}
  await search.fill('');
  await frame.getByLabel('Filter').selectOption('Reading');await count(2);
  await frame.getByLabel('Filter').selectOption('');
  await frame.getByTestId('primary-action').press('Space');
  await frame.getByLabel('Title').fill('Test book');
  await frame.getByLabel('Author').fill('Automation');
  await frame.getByText('Save',{exact:true}).press('Space');
  await frame.getByLabel('Status Test book').selectOption('Finished');
  await frame.getByText('Books 7 · Finished 3').waitFor();
  await page.waitForFunction(()=>Object.entries(localStorage).some(([k,v])=>k.startsWith('solaraith.studio.')&&v.includes('Test book')));
  await click('Refresh preview');
  await frame.getByText('Books 7 · Finished 3').waitFor();
  await frame.locator('article').filter({hasText:'Test book'}).getByText('Remove').press('Space');
  await frame.getByText('Books 6 · Finished 2').waitFor();
  await click('View source code');
  const files=await call(path+'/'+version.id+'/source');
  assert.equal(files['src/App.tsx'],sample);
  await page.locator('.source pre').getByText('export',{exact:true}).first().waitFor();
  assert.equal(await page.locator('.source pre').textContent(),sample);
  await shot('09-source');
  const download=page.waitForEvent('download');
  await click('Download ZIP');
  const zip=out+'/readflow.zip';
  await (await download).saveAs(zip);
  const names=execFileSync('unzip',['-Z1',zip],{encoding:'utf8'}).trim().split('\n');
  assert.deepEqual(names.sort(),Object.keys(files).sort());
  for(const file of names)assert.equal(execFileSync('unzip',['-p',zip,file],{encoding:'utf8'}),files[file]);
  await shot('10-delivery');
  assert.deepEqual(errors,[]);
  writeFileSync(out+'/evidence.json',JSON.stringify({mock:true,project,version,stages,hashes:Object.fromEntries(names.map(k=>[k,createHash('sha256').update(files[k]).digest('hex')]))},null,2));
  console.log('PASS consent, eight tasks, preview interactions, reload, breakpoints, viewer and ZIP');
  async function change(parent,prompt,restore=null) {
    const job=await call(path,{mode:'AGENTS',prompt,parent,restore});
    if(!restore){
      assert.equal(job.status,'PREPARED');
      await call(path+'/'+job.id+'/authorize',{approveRemote:true});
      await call(path+'/'+job.id+'/authorize',{approveRemote:true},409);
    }
    return finished(job.id);
  }
  const updated=await change(version.id,'Change the page heading to Updated library.');
  assert.equal(updated.number,2);
  assert.ok((await call(path+'/'+updated.id+'/source'))['src/App.tsx'].includes('Updated library'));
  const before=calls.length;
  const restored=await change(updated.id,'',version.id);
  assert.equal(restored.number,3);
  assert.equal(before,calls.length);
  assert.deepEqual(await call(path+'/'+restored.id+'/zip'),await call(path+'/'+version.id+'/zip'));
  for(const prompt of ['Fail import check','Reject this candidate']){
    const failed=await change(restored.id,prompt);
    assert.equal(failed.status,'FAILED');
    assert.equal(failed.number,null);
    assert.equal(failed.attempts,4);
    assert.match(failed.summary,prompt.startsWith('Fail')?/Artifact frontend/:/Code review blocked/);
    await call(path+'/'+failed.id+'/source',null,404);
    assert.equal((await call(path)).find(b=>b.number).id,restored.id);
  }
  console.log('PASS version changes, no-inference restore, invalid source, rejected review and prior release protection');
} finally {
  await browser.close();
  mock.close();
}
