// Submit the existing offline recovery to the disposable real workflow. No inference is needed.
import assert from 'node:assert/strict';
import {execFileSync} from 'node:child_process';
import {randomUUID} from 'node:crypto';
import {readFileSync,realpathSync} from 'node:fs';

const directory=realpathSync(process.argv[2]);
assert.match(directory,/^\/private\/tmp\/solaraith-review[.][A-Za-z0-9]+$/);
const scope=execFileSync('psql',['-XAtw','-h',directory,'-p','55532','-U','review','-d','phase1_test',
  '-c',"select current_database()||':'||current_setting('port')"],{encoding:'utf8'}).trim();
assert.equal(scope,'phase1_test:55532');
const exportDir=realpathSync(process.argv[3]);
assert.ok(exportDir.startsWith(directory+'/ais-offline-recovery.'));
const {username,password,project,job}=JSON.parse(readFileSync(directory+'/ais-login.json','utf8'));
assert.ok(username.startsWith('ais'));
const request=async(path,body,token)=>fetch('http://127.0.0.1:19542/api'+path,{
  method:body===undefined?'GET':'POST',
  headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},
  ...(body===undefined?{}:{body:JSON.stringify(body)})
});
async function json(path,body,token) {
  const r=await request(path,body,token);
  if(!r.ok) {
    const error=await r.json().catch(()=>({}));
    throw Error(path+' HTTP '+r.status+' '+(error.message??''));
  }
  return r.json();
}
const {token}=await json('/auth/login',{usernameOrEmail:username,password});
const builds='/projects/'+project+'/builds';
const review=builds+'/'+job+'/review';
const {history:before}=await json(review,undefined,token);
const original=before.find(r=>r.current&&r.stage==='FRONTEND');
assert.equal(original.state,'FAILED');
const approved=before.filter(r=>r.current&&r.state==='APPROVED').map(r=>r.id);
assert.equal(approved.length,2);
const workspace=async()=> (await json(builds,undefined,token)).find(b=>b.id===job);
const meters=await workspace();
const archive=exportDir+'/AIS-TaskFlow-recovered.zip';
const app=execFileSync('unzip',['-p',archive,'src/App.tsx'],{encoding:'utf8'});
const styles=execFileSync('unzip',['-p',archive,'src/styles.css'],{encoding:'utf8'});
const payload={requestId:randomUUID(),revisionId:original.id,number:original.number,app,styles};
const otherName='aispeer'+randomUUID().slice(0,8);
const peer=await json('/auth/register',{username:otherName,email:otherName+'@example.test',password:randomUUID()});
assert.equal((await request(review+'/recover',payload,peer.token)).status,404);
assert.equal((await request(review+'/recover',{...payload,number:original.number+1},token)).status,409);
assert.equal((await request(review+'/recover',{...payload,app:'x'.repeat(32001)},token)).status,400);
assert.equal((await request(review+'/approve',{requestId:randomUUID(),revisionId:original.id,number:original.number},token)).status,409);
console.log('Owner, revision, input-size and failed-approval gates passed');
const accepted=await json(review+'/recover',payload,token);
assert.deepEqual(await json(review+'/recover',payload,token),accepted);
assert.equal((await request(review+'/recover',{...payload,styles:styles+' '},token)).status,409);
console.log('Recovery request replay and content substitution checks passed');
let recovered;
const deadline=Date.now()+60000;
while(Date.now()<deadline) {
  const details=await json(review,undefined,token);
  assert.deepEqual(details.history.filter(h=>h.current&&h.state==='APPROVED').map(h=>h.id),approved);
  const current=details.history.find(h=>h.current&&h.stage==='FRONTEND');
  assert.equal(current.number,original.number+1);
  assert.deepEqual(current.inputs,original.inputs);
  if(current.state==='FAILED') throw Error('Recovery failed: '+current.diagnostic);
  if(current.state==='REVIEW') {recovered=current;break;}
  await new Promise(resolve=>setTimeout(resolve,350));
}
assert.ok(recovered,'Recovery review deadline');
const candidate=await json(review+'/revisions/'+recovered.id,undefined,token);
assert.equal(candidate.source['src/App.tsx'],app);
assert.equal(candidate.source['src/styles.css'],styles);
assert.ok(candidate.preview.script&&candidate.preview.stylesheet);
assert.match(candidate.provenance,/without inference/);
assert.deepEqual(candidate.inferredFiles,[]);
const after=await workspace();
assert.equal(after.attempts,meters.attempts);
assert.equal(after.tokens,meters.tokens);
assert.equal(after.number,null);
assert.equal(after.status,'AWAITING_REVIEW');
assert.ok(!(await json(review,undefined,token)).history.some(h=>h.stage==='BACKEND'));
console.log('Recovered Frontend r'+recovered.number+' awaits approval. Source matched, preview present, attempts and tokens unchanged.');
