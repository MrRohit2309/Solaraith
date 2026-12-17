// Run the repaired synthetic TaskFlow fixture against the built distribution only.
import assert from 'node:assert/strict';
import {join} from 'node:path';
import {chromium} from 'playwright-core';

const browser=await chromium.launch({channel:'chrome',headless:true,chromiumSandbox:true,timeout:15000});
try {
  const context=await browser.newContext({serviceWorkers:'block',acceptDownloads:false});
  const errors=[];
  await context.route('**/*',route=>{
    const url=new URL(route.request().url());
    if(url.origin!=='https://taskflow.invalid'||!/^\/(?:assets\/[\w-]+\.(?:js|css))?$/.test(url.pathname)) {
      errors.push('unexpected request');
      return route.abort();
    }
    return route.fulfill({path:join(process.argv[2],url.pathname==='/'?'index.html':url.pathname.slice(1)),
      headers:{'Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; base-uri 'none'; form-action 'none'"}});
  });
  const page=await context.newPage();
  page.setDefaultTimeout(3500);
  page.on('pageerror',()=>errors.push('runtime error'));
  await page.goto('https://taskflow.invalid');
  const rows=page.getByRole('listitem').filter({hasText:'Inspect capture'});
  await page.getByTestId('primary-input').fill('Inspect capture');
  await page.getByTestId('primary-action').click();
  await rows.waitFor();
  await page.reload();
  await rows.waitFor();
  await rows.getByRole('button',{name:'Complete',exact:true}).click();
  await page.getByText('Completed Tasks: 1',{exact:true}).waitFor();
  await page.reload();
  await rows.waitFor();
  await page.getByText('Completed Tasks: 1',{exact:true}).waitFor();
  await rows.getByRole('button',{name:'Delete',exact:true}).click();
  await rows.waitFor({state:'detached'});
  await page.reload();
  await page.getByText('Completed Tasks: 0',{exact:true}).waitFor();
  assert.equal(await rows.count(),0);
  assert.deepEqual(errors,[]);
} finally {await browser.close();}
