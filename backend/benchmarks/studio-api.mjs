// Explicit local integration fixtures. Run only against an isolated test database.
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {mkdirSync,writeFileSync,readFileSync,chmodSync} from 'node:fs';
import {execFileSync} from 'node:child_process';
import {join} from 'node:path';
const api=process.env.SOLARAITH_TEST_API_BASE??'http://127.0.0.1:18087/api';
const out=process.argv[2];
assert.ok(out?.startsWith('/'),'Pass an absolute temporary evidence directory.');
mkdirSync(out,{recursive:true,mode:0o700});
const log=(id,expected,actual)=>console.log(JSON.stringify({id,expected,actual,status:'PASS',method:'HTTP + PostgreSQL + local compiler'}));
async function call(path,body,token,expected) {
  const res=await fetch(api+path,{method:body?'POST':'GET',headers:{'Content-Type':'application/json',...(token?{Authorization:'Bearer '+token}:{})},body:body?JSON.stringify(body):undefined});
  if(expected){assert.equal(res.status,expected,path);return}
  if(!res.ok)throw Error(path+' · '+res.status+' · '+(await res.json()).message);
  return path.endsWith('/zip')?Buffer.from(await res.arrayBuffer()):res.json();
}
const register=async()=>{
  const username='fixture'+randomUUID().slice(0,8);
  return (await call('/auth/register',{username,email:username+'@example.test',password:randomUUID()})).token;
};
const token=await register(),other=await register();
const fixtures={
 CampusLib:'Create a campus library management application with book catalogue, search, student dashboard, book borrowing, returning, reservations and borrowing history.',
 ShopFlow:'Create a modern e-commerce website with product catalogue, categories, search, price filtering, shopping cart and simulated checkout.',
 TaskFlow:'Create a task management application with task creation, priorities, deadlines, status filters and a Kanban board.'
};
const data={};
async function run(name,prompt,restore=null,fail=false) {
  const item=data[name], path='/projects/'+item.id+'/builds';
  const parent=item.versions.at(-1)?.id??null;
  const body={prompt,restore,parent,ai:false,mode:"RULES"};
  const {id}=await call(path,body,token);
  if(!parent&&name==='CampusLib'){
    await call(path,body,token,409);
    log('duplicate','409','409');
  }
  let row;
  for(let n=0;n<300;n++){
    const history=await call(path,null,token);
    row=history.find(r=>r.id===id);
    if(row?.finished) break;
    await new Promise(resolve=>setTimeout(resolve,250));
  }
  if(fail){
    assert.equal(row.status,'FAILED');assert.equal(row.number,null);
    const versions=(await call(path,null,token)).filter(v=>v.number);
    assert.equal(versions[0].id,parent);
    log('failed change','No promotion',row.summary);return;
  }
  assert.equal(row?.status,'COMPLETED',JSON.stringify(row));
  assert.equal(row.parentId,parent);assert.equal(row.number,item.versions.length+1);assert.equal(row.attempts,0);
  assert.ok(JSON.parse(row.stages).some(s=>s.name==='Chrome runtime'&&s.status==='COMPLETED'),'Set SOLARAITH_BROWSER_TESTS=true');
  const files=await call(path+'/'+id+'/source',null,token);
  const zip=await call(path+'/'+id+'/zip',null,token);
  const preview=await call(path+'/'+id+'/preview',null,token);
  assert.ok(preview.script.length>5000&&preview.stylesheet.length>100);
  const folder=join(out,name+'-'+row.number);
  writeFileSync(folder+'.zip',zip);
  execFileSync('unzip',['-oq',folder+'.zip','-d',folder]);
  for(const [file,source] of Object.entries(files)) assert.equal(readFileSync(join(folder,file),'utf8'),source);
  assert.ok(!/workflow id|gemini api key|backend activation/i.test(JSON.stringify(files)));
  if(restore) {
    const original=item.versions.find(v=>v.id===restore);
    assert.deepEqual(zip,original.zip);assert.deepEqual(preview,original.preview);
  }
  item.versions.push({id,files,zip,preview});
  log(name+'-'+row.number,'Build, preview, source and extracted ZIP agree',JSON.parse(row.changed));
}
await call('/projects',{name:'Invalid',description:'Prepare backend activation command for workflow ID',studio:true},token,400);
log('operator guard','400','400');
for(const [name,description] of Object.entries(fixtures)){
  const {id}=await call('/projects',{name,description,studio:true},token);
  data[name]={id,versions:[]};
}
await Promise.all(Object.entries(fixtures).map(([name,prompt])=>run(name,prompt)));
await run('ShopFlow','Change the application to a dark blue theme.');
assert.deepEqual(Object.keys(data.ShopFlow.versions[0].files).filter(k=>data.ShopFlow.versions[0].files[k]!==data.ShopFlow.versions[1].files[k]),['src/theme.css']);
await run('ShopFlow','Add a wishlist page and allow users to add and remove products from the wishlist.');
await run('ShopFlow','Improve the mobile layout and replace the desktop sidebar with a mobile navigation menu.');
await run('ShopFlow','Install arbitrary shell scripts',null,true);
const shop=data.ShopFlow,library=data.CampusLib;
await run('ShopFlow','',shop.versions[0].id);
await run('ShopFlow','Add a wishlist page.');
const base='/projects/'+library.id+'/builds';
await call(base,null,other,404);
await call(base+'/'+shop.versions[0].id+'/zip',null,token,404);
await call(base,{parent:library.versions[0].id,restore:shop.versions[0].id},token,404);
await call(base,{prompt:'Dark blue',parent:null},token,409);
assert.deepEqual(await call(base+'/'+library.versions[0].id+'/zip',null,token),library.versions[0].zip);
assert.deepEqual(await call(base+'/'+library.versions[0].id+'/preview',null,token),library.versions[0].preview);
assert.equal((await call(base,null,token)).length,1);
log('isolation','Foreign reads/restores blocked, stale parent rejected, peer unchanged','404/409 and matching archive, preview and history');
const job=await call(base,{parent:library.versions[0].id,prompt:'Change the theme to navy',mode:'RULES'},token);
await call(base+'/'+job.id+'/cancel',{},token);
const aborted=(await call(base,null,token)).find(v=>v.id===job.id);
assert.equal(aborted.status,'CANCELLED');assert.equal(aborted.number,null);
assert.deepEqual(await call(base+'/'+library.versions[0].id+'/zip',null,token),library.versions[0].zip);
log('cancellation','No publication after cancellation','CANCELLED and prior ZIP preserved');
const session=join(out,'session.json');
writeFileSync(session,JSON.stringify({token,ids:Object.fromEntries(Object.entries(data).map(([k,v])=>[k,v.id]))}),{mode:0o600});
chmodSync(session,0o600);
