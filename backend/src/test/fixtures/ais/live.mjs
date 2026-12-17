// Explicit real-inference acceptance, against a server connected to a disposable fixture.
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {createHash,randomUUID} from 'node:crypto';
import {readFileSync,writeFileSync,realpathSync} from 'node:fs';
import {chromium} from 'playwright-core';

const directory=realpathSync(process.argv[2]);
assert.match(directory,/^\/private\/tmp\/solaraith-review[.][A-Za-z0-9]+$/);
assert.equal(readFileSync(directory+'/port','utf8').trim(),'55532');
const value=execFileSync('psql',['-XAtw','-h',directory,'-p','55532','-U','review','-d','phase1_test',
  '-c',"select current_database()||':'||current_setting('port')"],{encoding:'utf8'}).trim();
assert.equal(value,'phase1_test:55532');
const base='http://127.0.0.1:19542/api';
let token;
const request=async(path,body)=>fetch(base+path,{
  method:body===undefined?'GET':'POST',
  headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},
  ...(body===undefined?{}:{body:JSON.stringify(body)})
});
async function json(path,body) {
  const res=await request(path,body);
  assert.ok(res.ok,path+' returned HTTP '+res.status);
  return res.json();
}
const brief='Task manager for one person: create a task with a required Title, edit Title, toggle completion, delete tasks, and keep changes after reload using browser localStorage. Start with no tasks. Show Completed: N. No server, external database or search. Use a responsive single page. Use accessible names Title, Add task, Edit, Save, Complete and Delete. Mark Title primary-input and Add task primary-action via data-testid.';
const resume=process.argv.includes('--resume');
const mock=process.argv.includes('--mock');
const loginPath=directory+(mock?'/ais-mock-login.json':'/ais-login.json');
let login;
if(resume) {
  login=JSON.parse(readFileSync(loginPath,'utf8'));
  ({token}=await json('/auth/login',{usernameOrEmail:login.username,password:login.password}));
} else {
  const username='ais'+randomUUID().slice(0,8);
  login={username,password:randomUUID()};
  ({token}=await json('/auth/register',{...login,email:username+'@example.test'}));
}
const project=resume?{id:login.project}:await json('/projects',{name:mock?'AIS mock task verification':'AIS task verification',description:brief,studio:true});
const builds='/projects/'+project.id+'/builds';
const job=resume?{id:login.job}:await json(builds+'/reviews',{prompt:brief,policy:'AIS'});
if(!resume) writeFileSync(loginPath,JSON.stringify({...login,project:project.id,job:job.id}),{mode:0o600,flag:'wx'});
const path=builds+'/'+job.id+'/review';
const hash=bytes=>createHash('sha256').update(bytes).digest('hex');
const approved=[];
const decision=revision=>({requestId:randomUUID(),revisionId:revision.id,number:revision.number,digest:revision.digest});
if(resume) {
  const failed=(await json(path)).history.find(r=>r.current&&r.state==='FAILED');
  assert.equal(failed?.stage,'FRONTEND');
  await json(path+'/retry',decision(failed));
}
async function waitStage(stage) {
  const deadline=Date.now()+520000;
  while(Date.now()<deadline) {
    const state=await json(path);
    const revision=state.history.find(r=>r.current&&r.stage===stage);
    if(revision?.state==='FAILED') throw Error(stage+' failed: '+revision.diagnostic);
    if(['REVIEW','APPROVED'].includes(revision?.state)) return revision;
    await new Promise(resolve=>setTimeout(resolve,1000));
  }
  throw Error('Timed out waiting for '+stage);
}
for(const stage of ['REQUIREMENT','ARCHITECTURE','FRONTEND','BACKEND','DATABASE','TESTING','CODE_REVIEW','DEVOPS']) {
  const revision=await waitStage(stage);
  if(revision.state==='APPROVED') {approved.push(stage);continue;}
  const doc=await json(path+'/revisions/'+revision.id);
  if(stage==='ARCHITECTURE') assert.equal(doc.storage,'browser');
  if(stage==='FRONTEND') {
    const browser=await chromium.launch({channel:'chrome',headless:true,chromiumSandbox:true,timeout:15000});
    try {
      const context=await browser.newContext({serviceWorkers:'block',acceptDownloads:false});
      const page=await context.newPage();
      page.setDefaultTimeout(4000);
      const preview=doc.preview;
      const errors=[];
      page.on('pageerror',()=>errors.push('runtime error'));
      await context.route('**/*',route=>{
        const url=new URL(route.request().url());
        if(url.origin!=='https://ais.invalid') {errors.push('unexpected network request');return route.abort();}
        const bodies={
          '/':{body:'<!doctype html><html><head><link rel="stylesheet" href="/app.css"></head><body><div id="root"></div><script type="module" src="/app.js"></script></body></html>',contentType:'text/html'},
          '/app.js':{body:Buffer.from(preview.script,'base64'),contentType:'text/javascript'},
          '/app.css':{body:Buffer.from(preview.stylesheet,'base64'),contentType:'text/css'}
        };
        if(!bodies[url.pathname]) {errors.push('unexpected asset');return route.abort();}
        return route.fulfill({...bodies[url.pathname],headers:{'Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; form-action 'none'"}});
      });
      await page.goto('https://ais.invalid/');
      const input=page.getByTestId('primary-input');
      await input.fill('Original Task');
      await page.getByTestId('primary-action').click();
      await page.getByText('Original Task',{exact:true}).waitFor();
      console.log('Browser create passed');
      await page.getByRole('button',{name:'Edit',exact:true}).click();
      if(await input.count() && await input.isVisible()) await input.fill('Revised Task');
      else await page.getByRole('textbox').last().fill('Revised Task');
      await page.getByRole('button',{name:'Save',exact:true}).click();
      await page.getByText('Revised Task',{exact:true}).waitFor();
      console.log('Browser edit passed');
      await page.getByRole('button',{name:'Complete',exact:true}).click();
      await page.getByText(/Completed:\s*1/).waitFor();
      await page.reload();
      await page.getByText('Revised Task',{exact:true}).waitFor();
      await page.getByText(/Completed:\s*1/).waitFor();
      console.log('Browser complete and reload passed');
      await page.getByRole('button',{name:'Delete',exact:true}).click();
      await page.getByText('Revised Task',{exact:true}).waitFor({state:'detached'});
      await page.reload();
      await page.getByTestId('primary-action').waitFor();
      assert.equal(await page.getByText('Revised Task',{exact:true}).count(),0);
      assert.deepEqual(errors,[]);
      console.log('Browser delete and reload passed');
    } finally {await browser.close();}
  }
  await json(path+'/approve',decision(revision));
  approved.push(stage); console.log('Approved '+stage);
}
const releases=await json(builds);
const release=releases.find(b=>b.number===1);
assert.equal(release.generator,mock?'Adaptive AI Studio (mock)':'Adaptive AI Studio');
const response=await request(builds+'/'+release.id+'/zip');
assert.ok(response.ok);
const zip=Buffer.from(await response.arrayBuffer());
writeFileSync(directory+(mock?'/ais-mock.zip':'/ais.zip'),zip,{mode:0o600});
execFileSync('unzip',['-t',directory+(mock?'/ais-mock.zip':'/ais.zip')]);
console.log(JSON.stringify({approved,zipSha:hash(zip),attempts:release.attempts,reportedTokens:release.tokens}));
