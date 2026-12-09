// Run after studio-browser.mjs and the independent installation/build of ShopFlow-4.
import {chromium} from 'playwright-core';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {join} from 'node:path';
import {createServer} from 'node:http';

const output=process.argv[2];
const {token}=JSON.parse(readFileSync(join(output,'session.json')));
const api='http://127.0.0.1:18087/api';
const dashboard='http://127.0.0.1:15173';
const pass=(id,expected)=>console.log(JSON.stringify({id,expected,actual:'Assertions passed',method:'Chrome, local HTTP',status:'PASS'}));
const server=createServer((req,res)=>{
  if(!/^\/(?:assets\/[\w-]+\.(?:css|js))?$/.test(req.url))return res.writeHead(404).end();
  const file=req.url==='/'?'index.html':req.url.slice(1);
  res.writeHead(200,{'Content-Type':file.endsWith('.css')?'text/css':file.endsWith('.js')?'text/javascript':'text/html'});
  res.end(readFileSync(join(output,'ShopFlow-4/dist',file)));
});
await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
const browser=await chromium.launch({channel:'chrome',headless:true,chromiumSandbox:true});
try {
  const page=await browser.newPage({viewport:{width:1400,height:940}});
  page.setDefaultTimeout(9000);
  const errors=[];
  page.on('pageerror',e=>errors.push(e.name));
  await page.goto('http://127.0.0.1:'+server.address().port);
  const button=name=>page.getByRole('button',{name,exact:typeof name==='string'}).first();
  await button('Add to cart').click();
  await button('Cart (1)').click();
  await page.reload();
  await page.getByText('Total $32.00').waitFor();
  await button('Remove').click();
  await button('Cart (0)').waitFor();
  assert.equal(await page.locator('body').evaluate(el=>el.scrollWidth<=innerWidth),true);
  pass('standalone','Rebuilt ZIP runs independently, pointer clicks work, cart and route survive page reload');
  await page.evaluate(()=>{const key=Object.keys(localStorage).find(k=>k.startsWith('demo:v1:'));localStorage.setItem(key,'{corrupt')});
  await page.reload();
  await button('Cart (0)').waitFor();
  await page.setViewportSize({width:375,height:780});
  await button('Menu').click();
  await button('Shop').click();
  assert.equal(await page.locator('body').evaluate(el=>el.scrollWidth<=innerWidth),true);
  pass('mobile','Malformed local data recovers to the initial state and mobile navigation works');
  const post=async (path,body)=>{
    const response=await fetch(api+path,{method:'POST',headers:{Authorization:'Bearer '+token,'Content-Type':'application/json'},body:body&&JSON.stringify(body)});
    assert.equal(response.status,201);return response.json();
  };
  const project=await post('/projects',{name:'Pending workflow fixture',description:'Build an event discovery website with local registration.'});
  const run=await post('/projects/'+project.id+'/workflows?mode=FRONTEND_FIRST');
  assert.equal(run.status,'PENDING');
  await page.setViewportSize({width:1400,height:940});
  await page.goto(dashboard+'/login');
  await page.evaluate(([value,id])=>{
    sessionStorage.setItem('solaraith_token',value);
    sessionStorage.setItem('solaraith_selected_project_id',id);
  },[token,project.id]);
  await page.goto(dashboard+'/dashboard/project');
  await button('Start Workflow').waitFor();
  assert.equal(await page.getByText('WAITING',{exact:true}).count(),8);
  assert.equal(await page.getByText('COMPLETED',{exact:true}).count(),0);
  assert.equal(await page.getByText(/completed successfully/i).count(),0);
  assert.deepEqual(errors,[]);
  await page.screenshot({path:join(output,'pending.png'),fullPage:true});
  pass('pending','All eight legacy stages are waiting with no completed stages or cross-project completion messages');
} finally {
  await browser.close();server.close();
}
