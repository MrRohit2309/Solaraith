// Chrome automation against a local isolated studio-api.mjs run.
import {chromium} from 'playwright-core';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {join} from 'node:path';
const out=process.argv[2],origin=process.env.SOLARAITH_TEST_FRONTEND_ORIGIN??'http://127.0.0.1:15173';
const {token,ids}=JSON.parse(readFileSync(join(out,'session.json')));
const browser=await chromium.launch({channel:'chrome',headless:true,chromiumSandbox:true});
const page=await browser.newPage({viewport:{width:1480,height:1000},acceptDownloads:true});
page.setDefaultTimeout(9000);
const problems=[];
page.on('pageerror',e=>problems.push(e.message.slice(0,100)));
page.on('response',res=>{if(res.status()>=400&&res.url().startsWith('http://127.0.0.1')) problems.push(res.status()+' '+new URL(res.url()).pathname)});
page.on('console',msg=>{if(msg.type()==='error'&&!msg.text().includes('Content Security Policy')) problems.push(msg.text().slice(0,120))});
const button=(scope,name)=>scope.getByRole('button',{name,exact:typeof name==='string'}).first();
const click=async(scope,name)=>{
  const target=button(scope,name);
  await target.evaluate(el=>el.scrollIntoView({block:'center',behavior:'instant'}));
  // Playwright can misplace coordinates inside a cross-origin srcdoc frame.
  // Use native keyboard activation for frame buttons, pointer clicks in the host.
  if(scope===frame) await target.press('Space');
  else await target.click();
};
const frame=page.frameLocator('iframe[title="Generated website preview"]');
const text=async str=>frame.getByText(str,{exact:true}).first().waitFor();
const save=async name=>page.locator('iframe').screenshot({path:join(out,name+'.png')});
const ok=(id,expected)=>console.log(JSON.stringify({id,expected,actual:'Assertions passed',method:'Chrome / Playwright',status:'PASS'}));
async function open(name) {
  await page.evaluate(id=>sessionStorage.setItem('solaraith_selected_project_id',id),ids[name]);
  await page.goto(origin+'/dashboard/project');
  await frame.getByText(name,{exact:true}).first().waitFor();
  await page.locator('iframe').evaluate(async el=>{
    await Promise.all(document.getAnimations().filter(a=>a.effect?.getTiming().iterations===1).map(a=>a.finished.catch(()=>{})));
    el.scrollIntoView({block:'center'});
    await new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve)));
  });
}
async function refresh(){
  const old=await page.locator('iframe').elementHandle();
  await click(page,'Refresh preview');
  await old.waitForElementState('hidden');
  await frame.locator('main').waitFor();
}
try {
  await page.goto(origin+'/login');
  await page.evaluate(t=>sessionStorage.setItem('solaraith_token',t),token);
  await open('TaskFlow');
  await frame.getByLabel('Task',{exact:true}).fill('Release');await frame.getByRole('combobox',{name:'Priority',exact:true}).selectOption('High');
  await click(frame,'Add task');await text('Added');await frame.getByLabel('Move Release').selectOption('Done');await refresh();
  await text('Done · 1');await frame.getByLabel('Priority filter').selectOption('Low');await text('No matching records.');
  await frame.getByLabel('Priority filter').selectOption('High');await click(frame,'Edit');await frame.getByLabel('Task',{exact:true}).fill('Ship');await click(frame,'Save changes');
  await text('Ship');await save('tasks');await click(frame,'Delete');await click(frame,'Confirm delete');await text('Done · 0');
  ok('tasks','Create, priority, Kanban transition, reload, filter, edit, delete');
  await open('CampusLib');
  await frame.getByLabel('Search').fill('Odyssey');
  assert.equal(await frame.locator('article').count(),1);
  await click(frame,'Borrow');await refresh();
  await text('On loan to you');await click(frame,'Return');
  await click(frame,'Reserve');await click(frame,'My library');
  await text('Returned · The Odyssey');await text('Reserved');
  await click(frame,'Cancel reservation');await click(frame,'Catalogue');await save('library');
  await click(page,'View source code');
  await page.locator('.source pre').getByText('export',{exact:true}).first().waitFor();
  await click(page,/theme.css/);
  assert.equal(await page.locator('.source pre').textContent(),readFileSync(join(out,'CampusLib-1/src/theme.css'),'utf8'));
  const download=page.waitForEvent('download');await click(page,'Download ZIP');
  assert.deepEqual(readFileSync(await (await download).path()),readFileSync(join(out,'CampusLib-1.zip')));
  ok('library','Search, borrow, reload, return, history, reserve, cancel, source and downloaded ZIP');
  await open('ShopFlow');
  await page.getByLabel('Select version').selectOption({label:'v1.3'});
  await frame.locator('.shell.mobile').waitFor();
  await frame.getByLabel('Category').selectOption('Clothing');
  await frame.getByLabel('Max price').fill('30');
  await text('Everyday tee');assert.equal(await frame.locator('article').count(),1);
  await click(frame,'Save to wishlist');await text('Wishlist updated');await text('Remove from wishlist');
  await click(frame,'Add to cart');await text('Added to cart');await text('Cart (1)');await refresh();
  await text('Remove from wishlist');
  await click(frame,'Wishlist');await text('Everyday tee');await click(frame,'Remove from wishlist');
  await click(frame,/Cart \(1/);await click(frame,'Increase quantity');await text('Total $48.00');
  await click(frame,'Checkout');await click(frame,'Confirm demo order');await click(frame,'Orders');await text('Order 1 · $48.00');
  await click(page,'Desktop');assert.ok(await page.locator('iframe').evaluate(el=>el.getBoundingClientRect().width>768));
  await save('shop-desktop');
  await click(page,'Tablet');assert.ok(await page.locator('iframe').evaluate(el=>el.getBoundingClientRect().width<=768));
  await save('shop-tablet');
  await click(page,'Mobile');await click(frame,'Menu');await click(frame,'Shop');await save('shop-mobile');
  assert.equal(await frame.locator('body').evaluate(el=>el.scrollWidth<=innerWidth),true);
  assert.equal(await frame.locator('body').evaluate(el=>getComputedStyle(el).backgroundColor),'rgb(8, 24, 46)');
  assert.ok(await page.locator('iframe').evaluate(el=>el.getBoundingClientRect().width<=390));
  ok('shop','Search/filter, wishlist, cart persistence, checkout, historical theme and desktop/tablet/mobile previews');
  assert.deepEqual(problems,[]);
  ok('runtime','No page errors, console errors or local HTTP errors observed');
} catch(e) {
  console.error('Browser failure:',e.message.slice(0,650),problems.slice(0,6));
  console.error('Form state:',await frame.locator('form input').evaluateAll(inputs=>inputs.map(el=>[el.name,el.validity.valid,el.validationMessage])).catch(()=>[]));
  console.error('Visible preview:',(await frame.locator('body').innerText({timeout:1200}).catch(()=>'' )).slice(0,700));
  await page.screenshot({path:join(out,'failure.png')});process.exitCode=1;
} finally {await browser.close()}
