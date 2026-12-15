// Isolated Phase 1 acceptance run. Uses only an initialized disposable cluster and a loopback AI fixture.
import assert from 'node:assert/strict';
import {createServer} from 'node:http';
import {randomUUID,createHash} from 'node:crypto';
import {spawn,execFileSync} from 'node:child_process';
import {once} from 'node:events';
import {readFileSync,openSync,closeSync,writeFileSync,realpathSync,existsSync} from 'node:fs';
import {resolve} from 'node:path';
import {chromium} from 'playwright-core';

const dir=realpathSync(process.argv[2]), root=process.cwd();
assert.match(dir,/^\/private\/tmp\/solaraith-review\.[a-zA-Z0-9]+$/);
const origin='http://127.0.0.1:19532',api='http://127.0.0.1:19531/api';
const tokenKey=readFileSync(dir+'/jwt','utf8').trim();
const dbPassword=readFileSync(dir+'/db-pass','utf8').trim();
const port=existsSync(dir+'/port')?readFileSync(dir+'/port','utf8').trim():'55531';
assert.ok(['55531','55532'].includes(port));
const sql=query=>execFileSync('psql',['-XAtw','-h',dir,'-p',port,'-U','review','-d','phase1_test','-v','ON_ERROR_STOP=1','-c',query],{encoding:'utf8'}).trim();
assert.equal(sql("select current_database()||':'||current_setting('port')"),'phase1_test:'+port);
const ledger=()=>sql("select md5(coalesce(string_agg(row_to_json(l)::text,'|' order by workflow_id),'')) from remote_generation_ledger l");
const ledgerBefore=ledger();
const sha=value=>createHash('sha256').update(value).digest('hex');
const pause=ms=>new Promise(resolve=>setTimeout(resolve,ms));
async function until(fn,label,timeout=55000) {
  const deadline=Date.now()+timeout;
  while(Date.now()<deadline){const result=await fn();if(result)return result;await pause(165);}
  throw Error('Timeout waiting for '+label);
}
const checks=[];
function pass(label){checks.push(label);console.log('PASS',label);}
async function proof(name,focus=reviewPanel().getByRole('heading',{level:3})) {
  await focus.evaluate(element=>element.scrollIntoView({block:'center',behavior:'instant'}));
  await page.screenshot({path:dir+'/'+name+'.png'});
}
const calls=[];
const deletionTest=process.argv[3]==='--deletion';
let freeze=false;
let barrier;
function holdNextInference() {
  const release=Promise.withResolvers();
  const reached=Promise.withResolvers();
  barrier={release,reached};
  return {release:release.resolve,started:reached.promise};
}
const mock=createServer(async(req,res)=>{
  try {
    assert.equal(req.url,'/api/chat');let body='';for await(const chunk of req)body+=chunk;
    const data=JSON.parse(body);assert.equal(data.model,'phase1-taskflow');
    if(barrier) {
      const current=barrier;
      barrier=undefined;
      current.reached.resolve();
      await current.release.promise;
    }
    const fields=data.format.required,prompt=data.messages.at(-1).content;
    const output=Object.fromEntries(fields.map(f=>[f,'TaskFlow '+f]));
    if(fields.includes('purpose')){
      calls.push('Requirement');
      if(freeze)return;
      output.acceptance=prompt.includes('due date')?'Tasks have a due date':'List and add tasks';
      output.features=output.acceptance;
    }else if(fields.includes('routes')){
      calls.push('Architecture');output.routes='Task dashboard';output.components='Task form and task list';
      assert.ok(prompt.includes('Tasks have a due date'));
    }else if(fields.includes('source')){
      calls.push('Frontend');
      if(prompt.includes('Invalid fixture'))output.source='export default function App(){return <main className="card">{missingVariable}</main>}';
      else {
        const revised=prompt.includes('cream background');
        output.source=`import {useState} from 'react';
export default function App(){
 const [open,setOpen]=useState(false);
 const [tasks,setTasks]=useState<string[]>(()=>JSON.parse(localStorage.getItem('taskflow-fixture')||'[]'));
 return <main className="container" style={{background:'${revised?'#fff4da':'#fff'}',padding:20}}>
 <h1>TaskFlow</h1><p>Mock AI fixture · ${revised?'Cream theme':'Original theme'}</p>
 <button data-testid="primary-action" onClick={()=>setOpen(!open)}>{open?'Close editor':'Add task'}</button>
 {open&&<form onSubmit={e=>{e.preventDefault();const f=new FormData(e.currentTarget);const next=[...tasks,String(f.get('title'))+' · '+String(f.get('date'))];setTasks(next);localStorage.setItem('taskflow-fixture',JSON.stringify(next));setOpen(false)}}>
 <label>Title<input required name="title"/></label><label>Due date<input name="date" type="date"/></label><button>Save</button></form>}
 <ul>{tasks.map((t,i)=><li key={i}>{t}</li>)}</ul></main>;
}`;
      }
    }else{
      calls.push('Code review');assert.ok(prompt.includes('taskflow-fixture')&&prompt.includes('PASSED'));
      output.verdict='APPROVE';output.findings='The task form and local storage use the approved fields.';
    }
    res.writeHead(200,{'Content-Type':'application/json'});
    res.end(JSON.stringify({model:data.model,created_at:new Date().toISOString(),done:true,done_reason:'stop',
      message:{role:'assistant',content:JSON.stringify(output)},prompt_eval_count:20,eval_count:10}));
  }catch {res.writeHead(400);res.end();}
});
let backend,web,browser,page;
function child(cmd,args,env,name) {
  const fd=openSync(dir+'/'+name+'.log','a',0o600);
  try{return spawn(cmd,args,{env,stdio:['ignore',fd,fd]})}finally{closeSync(fd)}
}
async function stop(process,signal='SIGTERM') {
  if(!process || process.exitCode!==null || process.signalCode!==null)return;
  const exited=once(process,'exit');process.kill(signal);await exited;
}
async function boot(remote=false) {
  backend=child('java',['-Xmx384m','-jar',resolve('backend/target/backend-0.0.1-SNAPSHOT.jar')],{
    PATH:process.env.PATH,HOME:dir,TMPDIR:dir,JAVA_TOOL_OPTIONS:'-Djava.awt.headless=true',
    SERVER_ADDRESS:'127.0.0.1',PORT:'19531',DB_URL:'jdbc:postgresql://127.0.0.1:'+port+'/phase1_test',
    DB_USERNAME:'review',DB_PASSWORD:dbPassword,JWT_SECRET:tokenKey,JPA_DDL_AUTO:'validate',
    OLLAMA_BASE_URL:'http://127.0.0.1:19533',OLLAMA_MODEL:'phase1-taskflow',SOLARAITH_REMOTE_ENABLED:String(remote),
    SOLARAITH_STUDIO_ORCHESTRATION_ENABLED:String(deletionTest),
    SOLARAITH_MOCK_INFERENCE:'true',SOLARAITH_STAGE_REVIEWS:'true',SOLARAITH_WEBSITE_MAX_ATTEMPTS:'1',
    SOLARAITH_WEBSITE_DETERMINISTIC_STYLING:'true',SOLARAITH_WEBSITE_TOOLING_ROOT:root,CORS_ALLOWED_ORIGINS:origin
  },'backend');
  await until(async()=>{assert.equal(backend.exitCode,null,'isolated backend exited');return fetch(api+'/auth/me').then(r=>r.status===401).catch(()=>false)},'isolated backend');
}
let token,project,build,path,runpath;
async function request(url,{body,method,auth=token}={}) {
  return fetch(api+url,{method:method??(body?'POST':'GET'),headers:{'Content-Type':'application/json',...(auth?{Authorization:'Bearer '+auth}:{})},body:body?JSON.stringify(body):undefined});
}
async function json(url,options) {
  const r=await request(url,options);if(!r.ok)throw Error(url+' HTTP '+r.status+' '+(await r.text()).slice(0,260));return r.json();
}
async function account() {
  const username='rev'+randomUUID().slice(0,8),password=randomUUID();
  const {token}=await json('/auth/register',{body:{username,password,email:username+'@example.test'}});
  return {username,password,token};
}
const details=()=>json(path+'/review');
const decision=(r,extra={})=>({revisionId:r.id,number:r.number,digest:r.digest,requestId:randomUUID(),...extra});
const post=(action,body)=>request(path+'/review/'+action,{body});
const revision=r=>json(path+'/review/revisions/'+r.id);
async function stage(name,state='REVIEW') {
  return until(async()=>{
    const w=await details(),r=w.history.find(h=>h.current&&h.stage===name);
    if(r?.state==='FAILED'&&state!=='FAILED')throw Error(name+' failed: '+r.diagnostic);
    return r?.state===state?r:false;
  },name+' '+state);
}
const reviewPanel=()=>page.getByRole('region',{name:'Stage review'});
const uiClick=t=>reviewPanel().getByRole('button',{name:t,exact:true}).click();
const feedback=t=>reviewPanel().getByRole('textbox',{name:'Stage feedback'}).fill(t);
async function login(user) {
  await page.goto(origin+'/login');
  await page.getByPlaceholder('you@example.com').fill(user.username+'@example.test');
  await page.getByPlaceholder('Enter your password').fill(user.password);
  await page.getByRole('button',{name:'Sign In',exact:true}).click();
  await page.waitForURL('**/dashboard');
}
const errors=[];
async function openBrowser(user) {
  browser=await chromium.launch({channel:'chrome',chromiumSandbox:true,headless:true,args:['--disable-gpu']});
  page=await browser.newPage({viewport:{width:1350,height:950},reducedMotion:'reduce'});
  page.setDefaultTimeout(20000);
  page.on('pageerror',e=>errors.push(e.message));
  await login(user);
  if(build)await page.goto(origin+'/dashboard/project?project='+project+'&review='+build.id);
}

async function interruptQueuedApproval(approve) {
  // Hold the dispatcher's session lock only while simulating death before claim.
  const guard=spawn('psql',['-XAtqw','-h',dir,'-p',port,'-U','review','-d','phase1_test','-v','ON_ERROR_STOP=1']);
  let queued;
  try {
    guard.stdin.write("select pg_advisory_lock(1936876916,1);\n");
    await until(()=>sql("select count(*) from pg_locks where locktype='advisory' and classid=1936876916 and objid=1 and granted and pid in (select pid from pg_stat_activity where application_name='psql')")==='1','dispatch lock');
    const dup=await Promise.all([post('approve',approve),post('approve',approve)]);
    assert.ok(dup.every(r=>r.ok));
    queued=await stage('ARCHITECTURE','QUEUED');
    await stop(backend,'SIGKILL');
    assert.equal(sql("select state from studio_stage_revisions where id='"+queued.id+"'"),'QUEUED');
    assert.equal(sql("select count(*) from studio_review_decisions where request_id='"+approve.requestId+"'"),'1');
  } finally {
    guard.stdin.end();
    if(guard.exitCode===null)await once(guard,'exit');
  }
  await boot();
  const arch=await stage('ARCHITECTURE');
  assert.equal(arch.id,queued.id);
  assert.ok((await post('approve',approve)).ok);
  assert.deepEqual(arch.inputs,[{id:approve.revisionId,digest:approve.digest}]);
  pass('Queued dispatch and decision survive process death before claim, with exact approved inputs');
  return arch;
}

async function inspectRelease(releasePath,front,zipSha) {
  const approved=await revision(front);
  assert.deepEqual(await json(releasePath+'/source'),approved.source);
  assert.deepEqual(await json(releasePath+'/preview'),approved.preview);
  const button=page.getByRole('button',{name:'Download ZIP',exact:true});
  await button.waitFor();
  await page.frameLocator('iframe:not([data-candidate-path])').getByText(/Cream theme/).waitFor();
  await proof('06-release',button);
  const downloading=page.waitForEvent('download');
  await button.click();
  const archive=dir+'/TaskFlow.zip';
  await (await downloading).saveAs(archive);
  assert.equal(sha(readFileSync(archive)),zipSha);
  const entries=execFileSync('unzip',['-Z1',archive],{encoding:'utf8'}).trim().split('\n');
  assert.deepEqual(entries.sort(),Object.keys(approved.source).sort());
  for(const file of entries) {
    assert.equal(execFileSync('unzip',['-p',archive,file],{encoding:'utf8'}),approved.source[file]);
  }
  pass('Studio displays the approved preview and its downloaded ZIP matches every approved source file');
}
try{
  mock.listen(19533,'127.0.0.1');await once(mock,'listening');
  await boot();
  web=child(process.execPath,['node_modules/vite/bin/vite.js','preview','--host','127.0.0.1','--port','19532','--strictPort','--outDir',dir+'/web'],
    {PATH:process.env.PATH,HOME:dir},'web');
  await until(()=>fetch(origin).then(r=>r.ok).catch(()=>false),'frontend');
  const user=await account();token=user.token;
  if(deletionTest) {
    const {verifyDeletion}=await import('./project-deletion.mjs');
    await verifyDeletion({sql,request,json,account,decision,until,pass,dir,holdNextInference,
      dashboard:async()=>{await openBrowser(user);return page;}});
    assert.deepEqual(errors,[]);
    writeFileSync(dir+'/deletion.json',JSON.stringify({checks},null,2)+'\n');
    console.log(checks.length+' deletion checks passed');
  } else {
    await verifyStageReview(user);
  }
}catch(error){
  console.error('Acceptance stopped.',{browserConnected:browser?.isConnected(),pageClosed:page?.isClosed()});
  if(page&&!page.isClosed()&&browser?.isConnected()){
    console.error('Review panel:',(await reviewPanel().innerText({timeout:1500}).catch(()=>'' )).slice(0,700));
  }
  throw error;
}finally{
  if(browser)await browser.close();await stop(web);await stop(backend);mock.closeAllConnections();mock.close();
}

async function verifyStageReview(user) {
  await openBrowser(user);
  await page.goto(origin+'/dashboard/new');
  await page.locator('#new-project-workflow-mode').selectOption('REVIEW');
  await page.getByPlaceholder('e.g. Internship Management System').fill('TaskFlow');
  await page.locator('textarea').first().fill('Build TaskFlow with a task list and an add task form, using local browser storage.');
  await page.getByRole('button',{name:'Build application',exact:true}).click();
  await reviewPanel().waitFor();
  project=await page.evaluate(()=>sessionStorage.getItem('solaraith_selected_project_id'));
  const base='/projects/'+project+'/builds';
  [build]=await json(base);path=base+'/'+build.id;runpath='/projects/'+project+'/workflows/'+build.workflowRunId;
  let req=await stage('REQUIREMENT');
  assert.equal((await details()).history.length,1);assert.deepEqual(calls,['Requirement']);
  pass('Requirement executes and pauses with seven stages waiting');
  await pause(1100);assert.equal((await details()).history.length,1);
  pass('Architecture stays idle without approval');
  const peer=await account();assert.equal((await request(path+'/review',{auth:peer.token})).status,404);
  assert.equal((await request(path+'/review/approve',{auth:peer.token,body:decision(req)})).status,404);
  pass('Cross-owner reads and decisions rejected');
  await page.reload();await reviewPanel().getByText('requirement · revision 1',{exact:true}).waitFor();
  pass('Browser refresh preserves revision');await proof('01-requirement');
  await page.goto(origin+'/dashboard/agents');
  await page.getByRole('link',{name:'Open stage review'}).click();
  await reviewPanel().getByText('requirement · revision 1',{exact:true}).waitFor();
  pass('Command Center opens the persisted project and review');
  assert.equal(sql('select pg_try_advisory_lock(1936876916,1)'), 't');
  pass('Dispatcher releases its execution lock during human review');
  await browser.close();
  await stop(backend);await boot();assert.equal((await stage('REQUIREMENT')).id,req.id);assert.equal(calls.length,1);
  pass('Backend restart preserves approval wait without replay');
  await openBrowser(user);
  // The dashboard sign-out action clears session storage. Log in again with the normal login form.
  await page.getByRole('button',{name:/Developer/}).click();
  await page.getByRole('link',{name:'Sign Out'}).click();
  assert.equal(await page.evaluate(()=>sessionStorage.getItem('solaraith_token')),null);await login(user);
  await page.locator('a[href="/dashboard/project"]').first().click();
  await reviewPanel().getByText('requirement · revision 1',{exact:true}).waitFor();pass('New authenticated browser session resumes the same review');
  const tasks=await json(runpath+'/tasks');
  for(const [url,method] of [[runpath+'/start','POST'],[runpath+'/retry','POST'],[runpath+'/status?status=CANCELLED','PUT'],
    [runpath+'/tasks/'+tasks[0].id+'/status?status=RUNNING','PUT'],[path+'/resume-frontend','POST'],[path+'/cancel','POST'],[runpath+'/artifacts/zip','GET']])
    assert.ok([400,404,409].includes((await request(url,{method})).status),url);
  pass('Legacy execution, recovery, status and delivery entry points reject this run');
  await feedback('Add a due date field');await uiClick('Request Changes');
  await browser.close();
  const r2=await until(async()=>{const h=await stage('REQUIREMENT');return h.number===2&&h},'revised requirement');
  assert.notEqual(r2.id,req.id);assert.notEqual(r2.digest,req.digest);assert.deepEqual(calls,['Requirement','Requirement']);
  assert.match(JSON.stringify(await revision(r2)),/Tasks have a due date/);
  pass('Feedback reruns Requirement only with a new revision identity and digest');
  assert.match(JSON.stringify(await revision(req)),/List and add tasks/);pass('Previous validated output remains readable');
  assert.equal((await post('approve',decision(req))).status,409);
  assert.equal((await post('approve',decision(r2,{digest:'0'.repeat(64)}))).status,409);
  pass('Stale revision and mismatched current digest rejected');
  const approve=decision(r2);
  let arch=await interruptQueuedApproval(approve);
  assert.equal(calls.filter(x=>x==='Architecture').length,1);pass('Duplicate decisions advance exactly one stage');
  assert.equal((await post('approve',{...approve,digest:'0'.repeat(64)})).status,409);
  const races=await Promise.all([post('approve',decision(arch)),post('changes',decision(arch,{feedback:'Clarify the architecture'}))]);
  assert.deepEqual(races.map(r=>r.status).sort(),[200,409]);pass('Concurrent approval and feedback have one winner');
  if(races[1].ok){arch=await stage('ARCHITECTURE');assert.ok((await post('approve',decision(arch))).ok);}
  let front=await stage('FRONTEND');
  assert.equal((await request(path+'/zip')).status,404);
  const output=await revision(front);assert.ok(output.source['src/App.tsx']);assert.ok(output.preview.script);
  await openBrowser(user);
  await reviewPanel().getByRole('heading',{name:'frontend · revision 1'}).waitFor();
  await page.frameLocator('iframe').getByText('Original theme',{exact:false}).waitFor();
  await proof('02-frontend',page.locator('iframe'));pass('Validated candidate preview and source available before numbered release');
  await feedback('Use a cream background');await uiClick('Request Changes');
  await browser.close();
  const revised=await until(async()=>{const h=await stage('FRONTEND');return h.number===2&&h},'revised frontend');
  assert.match((await revision(revised)).source['src/App.tsx'],/#fff4da/);
  assert.ok(!(await revision(front)).source['src/App.tsx'].includes('#fff4da'));
  pass('Frontend revision applies feedback and preserves earlier source');
  await openBrowser(user);
  await reviewPanel().getByRole('heading',{name:'frontend · revision 2'}).waitFor();
  const revisedFrame=page.frameLocator('iframe[data-candidate-path$="/'+revised.id+'/preview"]');
  await revisedFrame.getByText('Cream theme',{exact:false}).waitFor();await proof('03-revised',page.locator('iframe'));
  for(const field of ['source','preview']) {
    assert.equal((await request(path+'/review/revisions/'+revised.id+'/'+field,{auth:peer.token})).status,404);
  }
  const panel=reviewPanel();
  await panel.locator('summary').filter({hasText:/^source$/i}).click();
  const source=panel.locator('pre').filter({hasText:'"src/App.tsx":'});
  assert.match(await source.innerText(),/#fff4da/);
  await proof('07-source',source);
  await panel.getByText('Revision and feedback history',{exact:true}).click();
  await panel.getByRole('button',{name:/frontend r1 · Superseded/i}).click();
  await page.frameLocator('iframe[data-candidate-path$="/'+front.id+'/preview"]').getByText(/Original theme/).waitFor();
  await proof('08-history',panel.getByText('Revision and feedback history',{exact:true}));
  pass('Owner views revised source and original preview via history, while another user cannot read either candidate endpoint');
  await browser.close();
  assert.ok((await post('changes',decision(revised,{feedback:'Invalid fixture'}))).ok);
  const failed=await stage('FRONTEND','FAILED');
  assert.equal((await request(path+'/review/revisions/'+failed.id+'/source')).status,404);
  assert.match((await revision(revised)).source['src/App.tsx'],/#fff4da/);
  pass('Failed revision has no candidate and previous validated version survives');
  assert.ok((await post('changes',decision(failed,{feedback:'Use a cream background'}))).ok);
  front=await stage('FRONTEND');
  await openBrowser(user);
  await uiClick('Approve & Continue');
  const back=await stage('BACKEND');
  assert.match((await revision(back)).reason,/browser-only/);
  assert.equal((await post('changes',decision(back,{feedback:'Add PostgreSQL'}))).status,400);
  await reviewPanel().getByText(/The approved browser-only architecture/).waitFor();
  await uiClick('Acknowledge deferral & continue');
  const database=await stage('DATABASE');assert.match((await revision(database)).reason,/browser storage/);
  await reviewPanel().getByText(/The approved architecture uses browser storage/).waitFor();
  await uiClick('Acknowledge deferral & continue');
  await stage('DATABASE','APPROVED');
  await browser.close();
  pass('Two browser-only deferrals require separate acknowledgements');
  const tested=await stage('TESTING');assert.equal((await revision(tested)).checks.browser,'PASSED');
  assert.ok((await post('approve',decision(tested))).ok);pass('Testing executes real compiler, build and browser checks');
  const reviewed=await stage('CODE_REVIEW');assert.ok((await post('approve',decision(reviewed))).ok);
  const devops=await stage('DEVOPS');assert.equal((await json(base)).filter(b=>b.number).length,0);
  pass('DevOps prepares delivery and waits for final approval');
  await openBrowser(user);
  await reviewPanel().getByRole('button',{name:'Approve final delivery'}).waitFor();
  await proof('04-final-review');await uiClick('Approve final delivery');
  const release=await until(async()=>(await json(base)).find(b=>b.number===1),'release');
  const zipPath=base+'/'+release.id+'/zip';
  const archive=await request(zipPath);assert.ok(archive.ok);const zipSha=sha(Buffer.from(await archive.arrayBuffer()));
  assert.equal(zipSha,(await revision(devops)).delivery.archiveHash);pass('Final approval publishes exactly the reviewed ZIP');
  await inspectRelease(base+'/'+release.id,front,zipSha);
  const approved=(await details()).history.filter(h=>h.current);
  assert.equal(approved.length,8);
  for(const h of approved) {
    assert.equal(h.state,'APPROVED');
    for(const input of h.inputs)assert.ok(approved.some(a=>a.id===input.id&&a.digest===input.digest));
  }
  pass('All eight approved stage heads resolve their dependency UUIDs and digests');
  const impact=await json(path+'/review/revisions/'+r2.id+'/impact');
  assert.equal(impact.artifacts.length,9);assert.equal(impact.revisions.length,7);assert.ok(impact.revisions.every(r=>r.state==='APPROVED'));
  pass('Reopen previews the seven dependent approvals');
  assert.equal((await post('reopen',decision(r2,{feedback:'Keep the due date',impact:'stale'}))).status,409);
  freeze=true;
  await reviewPanel().getByRole('button',{name:'requirement · APPROVED · r2',exact:true}).click();
  await feedback('Keep the due date');await uiClick('Review reopen impact');
  await reviewPanel().getByText('Affected artifacts (9)').waitFor();
  await proof('05-impact',reviewPanel().getByRole('group',{name:'Reopen confirmation'}));await uiClick('Confirm reopening');
  await until(()=>calls.filter(c=>c==='Requirement').length===3,'dispatch started');
  assert.equal((await details()).history.filter(h=>h.current&&h.state==='APPROVED').length,0);
  pass('Confirmed reopening atomically supersedes downstream approvals');
  await browser.close();
  await stop(backend,'SIGKILL');freeze=false;await boot();
  req=await stage('REQUIREMENT','FAILED');assert.match(req.diagnostic,/interrupted/i);
  assert.ok((await post('retry',decision(req))).ok);req=await stage('REQUIREMENT');
  pass('Interrupted dispatch recovered and explicitly retried once');
  assert.deepEqual(await json(base+'/'+release.id+'/preview'),(await revision(front)).preview);
  pass('Published preview survives failed revision and retry');
  assert.ok((await post('cancel',decision(req))).ok);
  assert.equal((await post('approve',decision(req))).status,409);assert.equal((await details()).status,'CANCELLED');
  assert.ok((await post('resume',decision(req))).ok);assert.equal((await stage('REQUIREMENT')).id,req.id);
  pass('Cancellation blocks execution and resume restores the waiting candidate');
  assert.equal(sha(Buffer.from(await (await request(zipPath)).arrayBuffer())),zipSha);pass('Reopening preserves the prior numbered release');
  const legacy=await json('/projects',{body:{name:'Legacy fixture',description:'Legacy browser project'}});
  const old=await json('/projects/'+legacy.id+'/workflows?mode=FRONTEND_FIRST',{method:'POST'});
  assert.equal((await json('/projects/'+legacy.id+'/workflows/'+old.id+'/tasks')).length,8);
  pass('Legacy non-interactive workflow creation and reads remain compatible');
  if(existsSync(dir+'/login-pass')){
    const historical=await json('/auth/login',{body:{usernameOrEmail:'reviewhistory',password:readFileSync(dir+'/login-pass','utf8').trim()}});
    const [archived]=await json('/projects',{auth:historical.token});
    const modes=await json('/projects/'+archived.id+'/workflows',{auth:historical.token});
    assert.deepEqual(modes.map(w=>w.mode).sort(),['FRONTEND_FIRST','FULL_STACK','STUDIO']);
    const archivedBase='/projects/'+archived.id+'/builds';
    const oldBuilds=await json(archivedBase,{auth:historical.token});
    assert.deepEqual(oldBuilds.map(b=>b.generator).sort(),['AI Agent Development','Rules']);
    for(const b of oldBuilds) {
      const source=await json(archivedBase+'/'+b.id+'/source',{auth:historical.token});
      assert.equal(source['README.md'],'Archived source');
    }
    pass('Historical Rules and AI Agent Development builds retain their source');
    pass('Pre-migration owner can log in and read all three historical workflow modes');
  }
  await browser.close();
  await stop(backend);await boot(true);
  const beforeConsent=calls.length;
  const other=await json('/projects',{body:{name:'Consent fixture',description:'Browser-only TaskFlow',studio:true}});
  const remoteBase='/projects/'+other.id+'/builds';
  const submitted=await json(remoteBase+'/reviews',{body:{prompt:'Build TaskFlow with local browser storage.'}});
  path=remoteBase+'/'+submitted.id;
  assert.equal(submitted.authorizationRequired,true);
  const pending=await stage('REQUIREMENT','QUEUED');
  assert.equal((await post('approve',decision(pending))).status,409);
  await pause(1500);assert.equal(calls.length,beforeConsent);
  assert.ok((await post('authorize',decision(pending))).ok);
  const consented=await stage('REQUIREMENT');
  assert.equal(calls.length,beforeConsent+1);
  assert.ok((await post('cancel',decision(consented))).ok);
  pass('Engineering approval cannot authorize inference; explicit consent releases only the loopback fixture');
  assert.equal(ledger(),ledgerBefore);pass('Existing remote ledger byte fingerprint unchanged during mock run');
  assert.deepEqual(errors,[]);pass('Dashboard and candidate previews produced no page errors');
  writeFileSync(dir+'/acceptance.json',JSON.stringify({checks,mockCalls:calls,release:release.id,zipSha,
    ledgerBefore,ledgerAfter:ledger(),approved:approved.map(({stage,id,number,digest,inputs})=>({stage,id,number,digest,inputs}))},null,2)+'\n');
  console.log(checks.length+' checks passed');
}
