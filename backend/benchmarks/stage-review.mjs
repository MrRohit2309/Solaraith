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
const registryTest=process.argv[3]==='--registry';
const archive=()=>sql("select md5(coalesce(string_agg(row_to_json(a)::text,'|' order by workflow_id),'')) from remote_generation_archive a");
const archiveBefore=registryTest?archive():null;
const nativeTest=registryTest||process.argv[3]==='--native';
let inferenceRequests=0;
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
  inferenceRequests++;
  if(nativeTest){res.writeHead(403);res.end();return;}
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
    }else if(fields.includes('source')||fields.includes('hooks')){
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
      if(fields.includes('hooks')){
        assert.ok(prompt.includes('Tasks have a due date')&&prompt.includes('Task form and task list'));
        assert.match(prompt,/Complete JSON within \d+ output tokens/);
        assert.equal(data.format.additionalProperties,false);
        output.hooks=['useState'];
        output.body=output.source.slice(output.source.indexOf('App(){')+6,-1);
        delete output.source;
        if(!prompt.includes('Invalid fixture')&&!deletionTest&&prompt.includes('cream background')&&!prompt.includes('Correction [')) {
          assert.match(prompt,/taskflow-fixture/);
          output.body='<html><body>bad response</body></html>';
        }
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
    ...(registryTest?{APP_STUDIO_REVIEW_POLL_MS:'200'}:{}),
    SOLARAITH_STUDIO_ORCHESTRATION_ENABLED:String(deletionTest),
    SOLARAITH_REMOTE_ENDPOINT:'http://127.0.0.1:19533/v1/chat/completions',
    SOLARAITH_MOCK_INFERENCE:String(!nativeTest),SOLARAITH_STAGE_REVIEWS:'true',SOLARAITH_WEBSITE_MAX_ATTEMPTS:deletionTest?'1':'2',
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
  const released=page.frameLocator('iframe:not([data-candidate-path])');
  if(nativeTest)await released.getByLabel('Owner',{exact:true}).waitFor();
  else {
    await released.getByText(/Cream theme/).waitFor();
    await proof('06-release',button);
  }
  const downloading=page.waitForEvent('download');
  await button.click();
  const archive=dir+(nativeTest?'/Native.zip':'/TaskFlow.zip');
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
  await boot(nativeTest);
  web=child(process.execPath,['node_modules/vite/bin/vite.js','preview','--host','127.0.0.1','--port','19532','--strictPort','--outDir',dir+'/web'],
    {PATH:process.env.PATH,HOME:dir},'web');
  await until(()=>fetch(origin).then(r=>r.ok).catch(()=>false),'frontend');
  const user=await account();token=user.token;
  if(registryTest) {
    const {verifyRegistry}=await import('./registry-acceptance.mjs');
    const releases=await verifyRegistry({json,request,post,decision,revision,details,stage,pass,until,sha,
      selectWorkspace:(id,b)=>{project=id;build=b;path='/projects/'+project+'/builds/'+build.id;},
      open:async()=>{await openBrowser(user);return page;},close:()=>browser.close()});
    assert.deepEqual(errors,[]);
    assert.equal(inferenceRequests,0);
    assert.equal(ledger(),ledgerBefore);
    assert.equal(archive(),archiveBefore);
    pass('Registry runs made no inference calls, raised no page errors and preserved both accounting tables');
    writeFileSync(dir+'/registry.json',JSON.stringify({checks,releases,inferenceRequests,
      ledgerUnchanged:true,archiveUnchanged:true},null,2)+'\n');
    console.log(checks.length+' registry checks passed');
  } else if(nativeTest) {
    await verifyNative(user);
  } else if(deletionTest) {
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
    if(nativeTest)console.error('Candidate:',(await page.frameLocator('iframe[data-candidate-path]').locator('main').innerText({timeout:1000}).catch(()=>'' )).slice(0,300));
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
  const totals=()=>sql(`select attempts||':'||tokens from application_builds where id='${build.id}'`);
  const events=id=>sql(`select count(*)||':'||sum(coalesce(prompt_tokens,0)+coalesce(completion_tokens,0)) from agent_logs where message like '%${id}%provider dispatch%'`);
  let req=await stage('REQUIREMENT');
  assert.equal(totals(),'1:30');assert.equal(events(req.id),'1:30');
  pass('A successful revision records exactly one provider dispatch and reported usage');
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
  assert.equal(output.provenance.styling,'Deterministic');
  assert.equal(output.provenance.implementation,'Mock component body');
  assert.match(output.provenance.scaffold,/Trusted React/);
  assert.equal((await revision(revised)).usage.attempts,2);
  assert.equal(events(revised.id),'2:60');
  assert.equal(sql(`select failure_category from agent_logs where message like '%${revised.id}%' and attempt_number=1`),'HTML');
  pass('Approved fields, trusted scaffold, rejected HTML and corrected component recorded on the same revision');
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
  assert.equal(events(failed.id),'2:60');
  assert.equal(totals(),calls.length+':'+calls.length*30);
  assert.equal((await post('approve',decision(failed))).status,409);
  pass('Exhaustion retains both attempts and rejects approval without counting compiler steps');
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
  assert.equal(events(req.id),'1:0');
  const beforeRetry=calls.length;
  const retry=decision(req);
  assert.ok((await post('retry',retry)).ok);assert.ok((await post('retry',retry)).ok);req=await stage('REQUIREMENT');
  assert.equal(calls.length,beforeRetry+1);
  assert.equal(events(req.id),'1:30');assert.equal(totals(),calls.length+':'+(calls.length-1)*30);
  pass('Worker death preserves dispatch with unknown tokens and duplicate retry records only one new event');
  pass('Interrupted dispatch recovered and explicitly retried once');
  assert.deepEqual(await json(base+'/'+release.id+'/preview'),(await revision(front)).preview);
  pass('Published preview survives failed revision and retry');
  assert.ok((await post('cancel',decision(req))).ok);
  assert.equal((await post('approve',decision(req))).status,409);assert.equal((await details()).status,'CANCELLED');
  assert.ok((await post('resume',decision(req))).ok);assert.equal((await stage('REQUIREMENT')).id,req.id);
  pass('Cancellation blocks execution and resume restores the waiting candidate');
  assert.equal(sha(Buffer.from(await (await request(zipPath)).arrayBuffer())),zipSha);pass('Reopening preserves the prior numbered release');
  const held=holdNextInference();
  try {
    assert.ok((await post('changes',decision(req,{feedback:'Keep the due date'}))).ok);
    await Promise.race([held.started,pause(15000).then(()=>{throw Error('No dispatch')})]);
    const running=await stage('REQUIREMENT','RUNNING');
    assert.ok((await post('cancel',decision(running))).ok);
  } finally {held.release()}
  await until(()=>totals()===calls.length+':'+(calls.length-1)*30,'late usage');
  const cancelled=await stage('REQUIREMENT','FAILED');
  assert.equal(events(cancelled.id),'1:30');
  assert.equal((await details()).status,'CANCELLED');
  assert.equal((await request(path+'/review/revisions/'+cancelled.id+'/source')).status,404);
  pass('Late response settles cancelled usage once without publishing stale work');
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

async function verifyNative(user) {
  const archived=archive();
  const prompt='Task management dashboard. Task creation, editing and deletion. Task title, description, priority and status. Task completion tracking. Search and filtering. Browser localStorage persistence. React and TypeScript frontend. No backend API or external database.';
  await openBrowser(user);
  await page.goto(origin+'/dashboard/new');
  await page.locator('#new-project-workflow-mode').selectOption('NATIVE');
  await page.getByPlaceholder('e.g. Internship Management System').fill('SAGE Interactive TaskFlow');
  await page.locator('textarea').first().fill(prompt);
  await page.getByRole('button',{name:'Build application',exact:true}).click();
  await reviewPanel().waitFor();
  project=await page.evaluate(()=>sessionStorage.getItem('solaraith_selected_project_id'));
  const base='/projects/'+project+'/builds';
  [build]=await json(base);path=base+'/'+build.id;
  const first=await stage('REQUIREMENT');
  assert.equal(build.generator,'Interactive · Native');
  assert.equal((await post('authorize',decision(first))).status,409);
  assert.equal(inferenceRequests,0);
  pass('Explicit Native selection works without credentials or an LLM and rejects remote authorization');
  const summary=()=>reviewPanel().locator('[aria-label="Native specification"]');
  await summary().getByText(/Change and filter status/).waitFor();
  assert.equal((await details()).history.length,1);
  pass('Structured requirements visible in Chrome with Architecture gated');
  await feedback('Add a Due Date field');await uiClick('Request Changes');
  const updated=async name=>until(async()=>{
    const r=await stage(name);
    return r.number===2?r:false;
  },name+' revision 2');
  const req=await updated('REQUIREMENT');
  const data=(await revision(req)).requirements;
  assert.deepEqual(data.entity.fields,['Title','Description','Priority','Status','Due Date']);
  assert.equal((await post('approve',decision(first))).status,409);
  pass('Requirement feedback appends Due Date and supersedes revision one');
  await browser.close();await stop(backend);await boot(true);await openBrowser(user);
  await summary().getByText(/Record Due Date/).waitFor();
  assert.deepEqual(await stage('REQUIREMENT'),req);
  assert.equal((await details()).history.length,2);
  pass('Restart preserves Native policy and exact waiting revision without advancing');
  const peer=await account();
  assert.equal((await request(path+'/review/revisions/'+req.id,{auth:peer.token})).status,404);
  assert.equal((await request(path+'/review/approve',{auth:peer.token,body:decision(req)})).status,404);
  pass('Another owner cannot read or approve a Native candidate');
  const duplicate=decision(req);
  assert.ok((await Promise.all([post('approve',duplicate),post('approve',duplicate)])).every(r=>r.ok));
  const original=await stage('ARCHITECTURE');
  const v1=await revision(original);
  assert.deepEqual(v1.requirementRef,{id:req.id,digest:req.digest});
  assert.deepEqual(v1.specification.collections,[data.entity]);
  assert.equal((await details()).history.filter(h=>h.stage==='ARCHITECTURE').length,1);
  pass('Duplicate decision creates exactly one Architecture bound to approved requirements');
  await summary().getByText(/SAGE v1/).waitFor();
  await feedback('Add an Owner field');await uiClick('Request Changes');
  const arch=await updated('ARCHITECTURE'),design=await revision(arch);
  const spec=design.specification;
  const fields=spec.sage.entities[0].fields;
  assert.deepEqual(fields.slice(0,-1),v1.specification.sage.entities[0].fields);
  assert.equal(fields.at(-1).name,'Owner');
  assert.equal(sha(JSON.stringify(spec)),design.specificationHash);
  assert.deepEqual(spec.sage.provenance,{policy:'NATIVE',planning:'deterministic',source:'deterministic'});
  assert.deepEqual(spec.routes,['records-0','dashboard']);
  await summary().getByText(/Owner \(text\)/).waitFor();
  assert.ok(!(await details()).history.some(h=>h.stage==='FRONTEND'));
  assert.equal((await post('approve',decision(original))).status,409);
  pass('Architecture revision adds Owner with stable previous IDs and Frontend still gated');
  await browser.close();
  const approvals=await Promise.all([post('approve',decision(arch)),post('approve',decision(arch))]);
  assert.deepEqual(approvals.map(r=>r.status).sort(),[200,409]);
  pass('Concurrent approvals admit one winner');
  const running=await stage('FRONTEND','RUNNING');
  assert.ok((await post('cancel',decision(running))).ok);
  const failed=await stage('FRONTEND','FAILED');
  assert.ok((await post('resume',decision(failed))).ok);
  assert.ok((await post('retry',decision(failed))).ok);
  const front=await stage('FRONTEND'),created=await revision(front);
  assert.equal(front.number,2);
  assert.equal((await request(path+'/review/revisions/'+running.id)).status,404);
  assert.equal(sql("select count(*) from workflow_agent_artifacts where stage_revision_id='"+running.id+"'"),'0');
  pass('Cancelled compilation cannot publish a candidate or handoff after retry');
  assert.deepEqual(created.architectureRef,{id:arch.id,digest:arch.digest});
  assert.equal(created.specificationHash,design.specificationHash);
  const model=JSON.parse(created.source['src/model.json']);
  for(const k of Object.keys(model))assert.deepEqual(model[k],spec[k]);
  pass('Exact approved revision, digest, routes and fields drive compiled React source');
  await openBrowser(user);
  const app=page.frameLocator('iframe[data-candidate-path]');
  const label=name=>app.getByLabel(name,{exact:true});
  const button=name=>app.getByRole('button',{name,exact:true});
  async function add(title) {
    for(const [field,value] of Object.entries({Title:title,Description:'Review demo',Priority:'High','Due Date':'2026-12-18',Owner:'Alex'}))
      await label(field).fill(value);
    await button('Add record').press('Enter');
    await app.getByText(title,{exact:true}).waitFor();
  }
  await add('Zebra');await add('Alpha');
  const cards=app.locator('article');
  const zebra=cards.filter({hasText:'Zebra'});
  assert.match(await zebra.innerText(),/2026-12-18 · Alex/);
  await zebra.getByText('Edit',{exact:true}).press('Enter');
  await label('Owner').fill('Sam');await button('Save changes').press('Enter');
  await zebra.getByText(/Sam/).waitFor();
  await label('Move Zebra').selectOption('Done');
  pass('Candidate Chrome preview creates tasks, edits Owner and tracks completion');
  await label('Search').fill('Sam');assert.equal(await cards.count(),1);
  await label('Search').fill('');await label('Status filter').selectOption('Done');
  assert.equal(await cards.count(),1);assert.equal(await zebra.count(),1);
  await label('Status filter').selectOption('');await button('Sort A–Z').press('Enter');
  assert.equal(await cards.first().locator('h3').innerText(),'Alpha');
  pass('Search across revised fields, status filtering and title sort work');
  await page.reload();await zebra.waitFor();
  assert.equal(await label('Move Zebra').inputValue(),'Done');
  assert.match(await zebra.innerText(),/Sam/);
  await zebra.getByText('Delete',{exact:true}).press('Enter');await button('Confirm delete').press('Enter');
  await zebra.waitFor({state:'detached'});
  await button('Overview').press('Enter');
  await app.getByRole('heading',{name:'Overview',exact:true}).waitFor();
  assert.equal(await cards.filter({hasText:'Tasks'}).locator('h2').innerText(),'1');
  pass('Reload preserves records and status, confirmed deletion updates dashboard count');
  await browser.close();
  let current=front;
  for(const next of ['BACKEND','DATABASE','TESTING','CODE_REVIEW','DEVOPS']) {
    assert.ok(!(await details()).history.some(r=>r.stage===next));
    assert.ok((await post('approve',decision(current))).ok);
    current=await stage(next);
    const output=await revision(current);
    if(next==='TESTING')assert.deepEqual(output.checks,{typecheck:true,bundle:true,regression:true,browser:'PASSED'});
    if(['BACKEND','DATABASE'].includes(next))assert.match(output.reason,/deferred/);
    if(next==='CODE_REVIEW')assert.ok(output.review.verifiedModelProperties.includes('collections'));
    pass(next+' waits for approval and produces a deterministic review candidate');
  }
  assert.ok(!(await json(base)).some(b=>b.number));
  const zipSha=(await revision(current)).delivery.archiveHash;
  assert.ok((await post('approve',decision(current))).ok);
  const release=(await json(base)).find(b=>b.number===1);
  assert.deepEqual(JSON.parse(release.specification),spec);
  await openBrowser(user);
  await inspectRelease(base+'/'+release.id,front,zipSha);
  const approvalsNow=(await details()).history.filter(r=>r.current&&r.state==='APPROVED');
  assert.equal(approvalsNow.length,8);
  assert.equal(sql("select count(*) from workflow_agent_artifacts where build_id='"+build.id+"' and (generation_method<>'DETERMINISTIC' or ai_usage is not null)"),'0');
  pass('All eight stages approved, exact release specification retained and no AI usage recorded');
  const impact=await json(path+'/review/revisions/'+req.id+'/impact');
  assert.equal(impact.revisions.length,7);
  assert.ok((await post('reopen',decision(req,{impact:impact.digest,feedback:'Use green'}))).ok);
  const replacement=await stage('REQUIREMENT');
  assert.equal((await details()).history.filter(r=>r.current).length,1);
  assert.deepEqual(await revision(arch),design);
  assert.equal((await post('approve',decision(arch))).status,409);
  assert.equal(sha(Buffer.from(await (await request(base+'/'+release.id+'/zip')).arrayBuffer())),zipSha);
  pass('Reopening invalidates seven downstream heads and retains approved history and release bytes');
  for(const name of (await details()).stages) {
    const head=await stage(name);
    if(name==='ARCHITECTURE') {
      const next=await revision(head);
      assert.deepEqual(next.requirementRef,{id:replacement.id,digest:replacement.digest});
      assert.equal(next.specification.theme,'green');
      assert.deepEqual(next.specification.collections,[data.entity]);
    }
    assert.ok((await post('approve',decision(head))).ok);
  }
  const newer=(await json(base)).find(b=>b.number===2);
  assert.equal(JSON.parse(newer.specification).theme,'green');
  assert.equal((await request(base,{body:{mode:'RULES',prompt:'Change the theme.',parent:newer.id}})).status,409);
  pass('A new release requires fresh approvals and a direct Rules edit cannot bypass review');
  const restored=await json(base,{body:{mode:'RULES',parent:newer.id,restore:release.id}});
  const saved=await until(async()=>{
    const row=(await json(base)).find(b=>b.id===restored.id);
    return row?.finished && row;
  },'historical release restore');
  assert.equal(saved.status,'COMPLETED');
  assert.equal(saved.restoredFrom,release.id);
  assert.deepEqual(JSON.parse(saved.specification),spec);
  assert.deepEqual(await json(base+'/'+saved.id+'/source'),created.source);
  assert.deepEqual(await json(base+'/'+saved.id+'/preview'),created.preview);
  assert.equal(sha(Buffer.from(await (await request(base+'/'+saved.id+'/zip')).arrayBuffer())),zipSha);
  pass('Restoring Native version one after a second release reproduces its specification, source, preview and ZIP');

  const other=await json('/projects',{body:{name:'Unsupported fixture',description:'Task list',studio:true}});
  const second='/projects/'+other.id+'/builds';
  const submitted=await json(second+'/reviews',{body:{prompt:'Task dashboard with Stripe payments.',policy:'NATIVE'}});
  path=second+'/'+submitted.id;
  const gap=await stage('REQUIREMENT');
  assert.ok((await revision(gap)).requirements.unsupported.some(s=>/payments/i.test(s)));
  assert.equal((await post('approve',decision(gap))).status,409);
  pass('Unsupported payments explicitly reported and blocked at approval');
  assert.equal((await request(path+'/review/revisions/'+arch.id)).status,404);
  assert.equal((await post('approve',decision(arch))).status,409);
  pass('Cross-workflow reads and approvals rejected for the same owner');
  assert.ok((await post('changes',decision(gap,{feedback:'Replace requirements: Manage tasks.'}))).ok);
  const clean=await updated('REQUIREMENT');
  assert.ok((await post('approve',decision(clean))).ok);
  const corrupt=await stage('ARCHITECTURE');
  // Corrupt this disposable candidate with a matching DB digest. The typed spec handoff must still disagree.
  sql("update studio_stage_revisions set output=replace(output,'Title','Altered'),digest=encode(sha256(convert_to(replace(output,'Title','Altered'),'UTF8')),'hex') where id='"+corrupt.id+"'");
  const changed=await stage('ARCHITECTURE');
  assert.notEqual(changed.digest,corrupt.digest);
  assert.equal((await post('approve',decision(changed))).status,409);
  assert.ok(!(await details()).history.some(r=>r.stage==='FRONTEND'));
  assert.ok((await post('cancel',decision(changed))).ok);
  pass('Rehashed tampered architecture rejected before compilation');
  assert.deepEqual(errors,[]);
  assert.equal(inferenceRequests,0);assert.equal(ledger(),ledgerBefore);assert.equal(archive(),archived);
  pass('Zero inference endpoint requests, no browser errors and unchanged live and archive accounting fingerprints');
  writeFileSync(dir+'/native.json',JSON.stringify({checks,inferenceRequests,ledgerUnchanged:true,archiveUnchanged:true,
    specificationHash:design.specificationHash,zipSha,approved:approvalsNow.map(({stage,number,digest})=>({stage,number,digest}))},null,2)+'\n');
  console.log(checks.length+' Native checks passed');
}
