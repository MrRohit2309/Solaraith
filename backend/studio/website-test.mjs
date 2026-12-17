// The trusted runner sees a Vite distribution only. No generated Node scripts or selectors.
import {chromium} from 'playwright-core';
import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';
import {aisPrimary,aisPrimaryFields,aisSearch} from './ais-browser-controls.mjs';

const input=JSON.parse(readFileSync('acceptance.json','utf8'));
const criteria=Array.isArray(input)?input.join('\n'):input.criteria;
const browser=await chromium.launch({channel:'chrome',headless:true,chromiumSandbox:true,timeout:15000});
let check='load';
try {
  const context=await browser.newContext({serviceWorkers:'block',acceptDownloads:false});
  const errors=[];
  context.on('page',page=>page.on('pageerror',()=>errors.push('runtime error')));
  await context.route('**/*',route=>{
    const url=new URL(route.request().url());
    if(url.origin!=='https://studio.invalid'||!/^\/(?:assets\/[\w-]+\.(?:js|css))?$/.test(url.pathname)) {
      errors.push('unexpected request');
      return route.abort();
    }
    const path=url.pathname==='/'?'index.html':url.pathname.slice(1);
    return route.fulfill({body:readFileSync('dist/'+path),contentType:path.endsWith('.js')?'text/javascript':path.endsWith('.css')?'text/css':'text/html',
      headers:{'Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'"}});
  });
  const page=await context.newPage();
  page.setDefaultTimeout(3500);
  await page.goto('https://studio.invalid/');
  const root=page.locator('#root');
  await root.locator('>*').first().waitFor();
  for(const width of [1440,768,390]) {
    check='layout at '+width+'px';
    await page.setViewportSize({width,height:900});
    await page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
    assert.ok((await root.innerText()).trim().length>0);
    assert.ok(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
  }
  if(input.searchRequired ?? /\bsearch\b/i.test(criteria)) {
    check='search control';
    const search=input.aisSemantic?await aisSearch(root):page.locator('input[type=search],input[placeholder*="search" i],input[aria-label*="search" i],input[placeholder*="find" i]').first();
    const all=await root.innerText();
    await search.fill('solaraith-missing-73e59f');
    await page.waitForFunction(old=>document.getElementById('root')?.innerText!==old,all);
    await search.clear();
    await page.waitForFunction(old=>document.getElementById('root')?.innerText===old,all);
  }
  if(input.aisSemantic) check='primary action resolution';
  const primary=input.aisSemantic?await aisPrimary(root):page.getByTestId('primary-action');
  if(input.preparePrimary) {
    check='primary text input preparation';
    const marked=root.getByTestId('primary-input');
    const fields=input.aisSemantic?await aisPrimaryFields(root,primary):await (await marked.count() ? marked : primary.locator('xpath=ancestor::form[1]').locator(
      'input:visible[required]:is([type=text],[type=search],:not([type])),textarea:visible[required]')).all();
    for(const field of fields) {
      if(await field.isVisible() && await field.isEditable() && !(await field.inputValue()).trim())
        await field.fill('Sample record');
    }
  }
  check='primary click and visible content update';
  const before=await root.innerText();
  await primary.click();
  await page.waitForFunction(old=>document.getElementById('root')?.innerText!==old,before);
  assert.ok((await root.innerText()).trim().length>0);
  check='reload and runtime errors';
  await page.reload();
  await root.locator('>*').first().waitFor();
  if(input.scenario) {
    check='scenario behavior';
    const {exercise}=await import('../benchmarks/interactive-behavior.mjs');
    await exercise(page,input.scenario);
  }
  assert.deepEqual(errors,[]);
} catch {
  console.error('Failed '+check+'.');
  process.exitCode=1;
} finally {await browser.close();}
