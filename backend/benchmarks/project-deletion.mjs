// Invoked by stage-review.mjs --deletion inside its isolated database and loopback harness.
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {spawn} from 'node:child_process';
import {once} from 'node:events';

export async function verifyDeletion({sql, request, json, account, decision, until, pass, dir,
                                      holdNextInference, dashboard}) {
  assert.equal(sql("select current_database()||':'||current_setting('port')"),'phase1_test:55532');
  assert.equal(sql("select 'remote_generation_archive'::regclass"),'remote_generation_archive');
  const peer=await account();
  const prompt='Build a task list with a due date and local browser storage.';
  const created=new Set();
  async function create(name,studio=true) {
    const project=await json('/projects',{body:{name,description:prompt,studio}});
    assert.match(project.id,/^[a-f0-9-]{36}$/);
    created.add(project.id);
    return project.id;
  }
  const builds=id=>'/projects/'+id+'/builds';
  const workflows=id=>'/projects/'+id+'/workflows';
  async function remove(id,auth) {
    assert.ok(created.has(id));
    return request('/projects/'+id,{method:'DELETE',auth});
  }
  async function deleted(id) {
    assert.equal((await remove(id)).status,204);
    assert.equal((await request('/projects/'+id)).status,404);
    assert.equal(sql(`select count(*) from projects where id='${id}'`),'0');
  }
  async function conflict(id) {
    const result=await remove(id);
    assert.equal(result.status,409);
    assert.match((await result.json()).message,/cancel.*wait.*retry/i);
  }
  async function drained(id) {
    await until(async()=>{
      const response=await remove(id);
      if(response.status===409)return false;
      assert.equal(response.status,204);
      return true;
    },'cancelled worker to release project');
  }
  async function waitForRequest(block) {
    let timer;
    try {
      await Promise.race([block.started,new Promise((_,reject)=>{
        timer=setTimeout(()=>reject(Error('Worker did not reach local mock')),15000);
      })]);
    } finally { clearTimeout(timer); }
  }

  // Include all unrelated users' projects, their releases and durable accounting.
  const before=sql('select coalesce(string_agg(id::text,\',\' order by id),\'\') from projects');
  const unrelated=()=>sql(`select md5(string_agg(row_to_json(b)::text,'|' order by id))
    from application_builds b where project_id=any(string_to_array('${before}',',')::uuid[]);
    select md5(string_agg(row_to_json(l)::text,'|' order by workflow_id))
    from remote_generation_ledger l where project_id=any(string_to_array('${before}',',')::uuid[])`);
  const fingerprint=unrelated();
  const kept=await create('Owner isolation');
  assert.equal((await remove(kept,peer.token)).status,404);
  assert.equal((await request('/projects/'+kept)).status,200);
  pass('Cross-owner deletion returns 404 and leaves the owner record intact');
  await deleted(await create('Empty project',false));
  pass('Empty project deletion');

  const legacy=await create('Legacy project',false);
  const run=await json(workflows(legacy)+'?mode=FRONTEND_FIRST',{method:'POST'});
  const [task]=await json(workflows(legacy)+'/'+run.id+'/tasks');
  sql(`insert into generated_files(id,project_id,workflow_run_id,path,content,version,generation_source,created_at,updated_at)
       values(gen_random_uuid(),'${legacy}','${run.id}','index.html','legacy',1,'DETERMINISTIC',now(),now()),
             (gen_random_uuid(),'${legacy}',null,'notes.md','historical',1,'DETERMINISTIC',now(),now());
       insert into agent_logs(id,workflow_task_id,level,message,timestamp,failure_category,generation_source,artifact_path)
       values(gen_random_uuid(),'${task.id}','ERROR','provider=openai-compatible context=1200, maxOutput=300',
              now(),'QUOTA_OR_BILLING','AI','frontend/src/App.tsx')`);
  await deleted(legacy);
  assert.equal(sql(`select count(*) from generated_files where project_id='${legacy}';
    select count(*) from agent_logs where workflow_task_id='${task.id}';
    select count(*) from workflow_tasks where workflow_run_id='${run.id}'`),'0\n0\n0');
  pass('Legacy workflow deletion removes linked and unlinked files, logs and tasks');
  assert.equal(sql(`select request_count,reserved_tokens,app_requests,blocked,reconstructed
    from remote_generation_archive where workflow_id='${run.id}'`),'1|1500|1|t|t');
  pass('Pre-ledger remote evidence is reconstructed before deleting logs');

  // Reproduce the interval between a legacy start locking its run and updating status.
  const competing=await create('Claim in progress',false);
  const claimed=await json(workflows(competing),{method:'POST'});
  const appName='lock-'+randomUUID();
  const connection=spawn('psql',['-XAtqw','-h',dir,'-p','55532','-U','review','-d','phase1_test',
    '-v','ON_ERROR_STOP=1'],{env:{PATH:process.env.PATH,PGAPPNAME:appName}});
  try {
    connection.stdin.write(`begin; select id from workflow_runs where id='${claimed.id}' for update;\n`);
    await until(()=>sql(`select count(*) from pg_stat_activity where application_name='${appName}'
      and state='idle in transaction' and query like '%for update%'`)==='1','run lock',5000);
    await conflict(competing);
    assert.equal(sql(`select status from workflow_runs where id='${claimed.id}'`),'PENDING');
  } finally {
    connection.stdin.end('rollback;\n');
    if(connection.exitCode===null)await once(connection,'exit');
  }
  await deleted(competing);
  pass('Concurrent workflow row lock returns conflict before state changes and releases cleanly');

  const paused=await create('Waiting for review');
  const waiting=await json(builds(paused)+'/reviews',{body:{prompt}});
  const waitingPath=builds(paused)+'/'+waiting.id+'/review';
  await until(async()=> (await json(waitingPath)).status==='AWAITING_REVIEW','waiting review');
  await drained(paused);
  assert.equal(sql(`select count(*) from studio_stage_revisions where build_id='${waiting.id}'`),'0');
  pass('Paused human review is deletable even with its enclosing workflow marked running');

  const stalled=await create('Legacy worker',false);
  const legacyRun=await json(workflows(stalled),{method:'POST'});
  const legacyPath=workflows(stalled)+'/'+legacyRun.id;
  const pending=holdNextInference();
  const queued=await create('Queued Rules build');
  try {
    await json(legacyPath+'/start',{method:'POST'});
    await waitForRequest(pending);
    await conflict(stalled);
    await json(builds(queued),{body:{mode:'RULES',prompt}});
    await conflict(queued);
    pass('Real legacy execution and queued Rules submission both reject deletion');
    await json(legacyPath+'/status?status=CANCELLED',{method:'PUT'});
    await conflict(stalled);
    pass('Legacy cancellation cannot race deletion while execution drains');
    await deleted(await create('Unrelated concurrent project'));
    pass('A worker in another project does not block deletion');
  } finally { pending.release(); }
  await drained(stalled);
  await until(async()=>{
    const [head]=await json(builds(queued));
    if(head.finished)assert.equal(head.status,'COMPLETED');
    return head.number===1;
  },'Rules release');
  const [native]=await json(builds(queued));
  assert.equal(native.attempts,0);
  assert.equal(native.workflowRunId,null);
  assert.deepEqual(JSON.parse(native.specification).sage.provenance,
    {policy:'NATIVE',planning:'deterministic',source:'deterministic'});
  await deleted(queued);
  assert.equal(sql(`select count(*) from application_builds where project_id='${queued}'`),'0');
  assert.equal(sql(`select count(*) from remote_generation_archive where project_id='${queued}'`),'0');
  pass('Native release persists its policy and deletes without creating remote usage');
  pass('Cancelled legacy project and completed Rule-Based Studio release deletion');

  const cancelling=await create('Automatic cancellation');
  const automaticGate=holdNextInference();
  try {
    const attempt=await json(builds(cancelling),{body:{mode:'AGENTS',prompt}});
    await waitForRequest(automaticGate);
    await conflict(cancelling);
    await json(builds(cancelling)+'/'+attempt.id+'/cancel',{method:'POST'});
  } finally { automaticGate.release(); }
  await drained(cancelling);
  pass('Active automatic Studio returns conflict and cancelled Studio can be removed after drain');

  const automatic=await create('Linked automatic Studio');
  const linked=await json(builds(automatic),{body:{mode:'AGENTS',prompt}});
  assert.ok(linked.workflowRunId);
  await until(async()=>{
    const [head]=await json(builds(automatic));
    if(head.finished)assert.equal(head.status,'COMPLETED',head.summary);
    return head.number===1;
  },'linked automatic Studio release');
  assert.equal(sql(`select count(*) from workflow_agent_artifacts where build_id='${linked.id}'`),'9');
  await deleted(automatic);
  assert.equal(sql(`select count(*) from workflow_agent_artifacts where build_id='${linked.id}'`),'0');
  pass('Linked automatic Studio deletion removes nine typed handoffs');

  const failed=await create('Failed Studio');
  const failedRun=await json(builds(failed),{body:{mode:'AGENTS',prompt:prompt+' Invalid fixture'}});
  await until(async()=> (await json(builds(failed)))[0].finished,'invalid fixture failure');
  assert.ok(['FAILED','BLOCKED'].includes((await json(builds(failed)))[0].status));
  await deleted(failed);
  assert.equal(sql(`select count(*) from workflow_runs where id='${failedRun.workflowRunId}'`),'0');
  pass('Failed linked Studio deletion');

  const active=await create('Interactive worker');
  const held=holdNextInference();
  try {
    const build=await json(builds(active)+'/reviews',{body:{prompt}});
    await waitForRequest(held);
    const review=builds(active)+'/'+build.id+'/review';
    const [revision]=(await json(review)).history;
    assert.equal(revision.state,'RUNNING');
    await conflict(active);
    await json(review+'/cancel',{body:decision(revision)});
    await conflict(active);
  } finally { held.release(); }
  await drained(active);
  pass('Review worker holds its project through cancellation and permits deletion after exit');

  const project=await create('Dashboard deletion');
  const workspace=await json(builds(project)+'/reviews',{body:{prompt}});
  const review=builds(project)+'/'+workspace.id+'/review';
  const current=stage=>until(async()=>{
    const row=(await json(review)).history.find(r=>r.current&&r.stage===stage);
    if(row?.state==='FAILED')throw Error(row.diagnostic);
    return row?.state==='REVIEW'&&row;
  },stage);
  await json(review+'/changes',{body:decision(await current('REQUIREMENT'),{feedback:'Include a due date'})});
  await current('REQUIREMENT');
  assert.equal((await json(builds(project))).some(b=>b.number!=null),false);
  assert.equal(sql(`select count(*) from studio_stage_revisions where build_id='${workspace.id}'`),'2');
  pass('Interactive revision still waits for approval before architecture and publication');
  for(const stage of (await json(review)).stages) {
    await json(review+'/approve',{body:decision(await current(stage))});
  }
  const scope=workspace.workflowRunId;
  const id=workspace.id;
  const [release]=await json(builds(project));
  assert.equal(release.number,1);
  assert.equal(sql(`select last_release from studio_reviews where build_id='${id}'`),release.id);
  sql(`insert into remote_generation_ledger(project_id,workflow_id,request_count,reserved_tokens,estimated_cost,
          app_requests,style_requests,unavailable_failures,unavailable_since,blocked)
       values('${project}','${scope}',6,98765,0.125,2,1,3,now(),true)`);
  const counters='request_count,reserved_tokens,estimated_cost,app_requests,style_requests,unavailable_failures,unavailable_since,blocked,updated_at';
  const original=sql(`select ${counters} from remote_generation_ledger where workflow_id='${scope}'`);
  const counts=()=>sql(`select count(*) from studio_review_decisions where build_id='${id}';
    select count(*) from studio_stage_revisions where build_id='${id}';
    select count(*) from studio_reviews where build_id='${id}';
    select count(*) from workflow_agent_artifacts where build_id='${id}';
    select count(*) from application_builds where project_id='${project}';
    select count(*) from workflow_tasks where workflow_run_id='${scope}';
    select count(*) from workflow_runs where project_id='${project}';
    select count(*) from remote_generation_ledger where project_id='${project}';
    select count(*) from projects where id='${project}'`);
  const intact=counts();
  assert.equal(intact,'9\n9\n1\n10\n2\n8\n1\n1\n1');
  // An additional test-only FK rejects the last statement after every child delete.
  const blocker='fixture_'+randomUUID().replaceAll('-','');
  sql(`create table ${blocker}(id uuid primary key references projects(id));
       insert into ${blocker} values('${project}')`);
  try {
    assert.equal((await remove(project)).status,500);
    assert.equal(counts(),intact);
    assert.equal(sql(`select count(*) from remote_generation_archive where workflow_id='${scope}'`),'0');
    assert.equal(sql(`select ${counters} from remote_generation_ledger where workflow_id='${scope}'`),original);
  } finally { sql(`drop table ${blocker}`); }
  pass('Injected last-statement failure rolls back every child deletion and accounting change');

  const pendingRun=await json(workflows(project),{method:'POST'});
  const gate=holdNextInference();
  const page=await dashboard();
  const open=page.getByRole('button',{name:'Delete Dashboard deletion',exact:true});
  const confirm=page.getByRole('button',{name:'Delete',exact:true});
  try {
    await json(workflows(project)+'/'+pendingRun.id+'/start',{method:'POST'});
    await waitForRequest(gate);
    await open.click();
    await confirm.click();
    await page.getByRole('alert').filter({hasText:/Cancel it or wait/}).waitFor();
    await page.screenshot({path:dir+'/deletion-conflict.png'});
    pass('Dashboard displays actionable HTTP 409 and keeps the confirmation open');
    await json(workflows(project)+'/'+pendingRun.id+'/status?status=CANCELLED',{method:'PUT'});
  } finally { gate.release(); }
  await until(()=>sql("select count(*) from pg_locks where locktype='advisory' and mode='ShareLock'")==='0','worker drain');
  const response=page.waitForResponse(r=>r.request().method()==='DELETE'&&r.url().endsWith('/projects/'+project));
  await confirm.click();
  assert.equal((await response).status(),204);
  await open.waitFor({state:'detached'});
  await page.reload();
  const remaining=page.getByRole('button',{name:'Delete Owner isolation',exact:true});
  await remaining.waitFor();
  await remaining.evaluate(button=>button.scrollIntoView({block:'center',behavior:'instant'}));
  await page.waitForFunction(()=>{
    const button=document.querySelector('button[aria-label="Delete Owner isolation"]');
    if(!button)return false;
    for(let node=button;node;node=node.parentElement) {
      if(Number(getComputedStyle(node).opacity)<0.95)return false;
    }
    return true;
  });
  assert.equal(await open.count(),0);
  await page.screenshot({path:dir+'/deletion-success.png'});
  assert.equal(counts(),Array(9).fill(0).join('\n'));
  pass('Dashboard retry deletes interactive revisions, decisions, linked workspace and numbered release');
  assert.equal(sql(`select ${counters} from remote_generation_archive where workflow_id='${scope}' and not reconstructed`),original);
  pass('Retired scope keeps exact request, token, cost, file, backoff, timestamp and blocking counters');
  assert.equal(unrelated(),fingerprint);
  assert.equal((await request('/projects/'+kept)).status,200);
  pass('Unrelated owners, projects, application builds and live ledger preserved');
}
