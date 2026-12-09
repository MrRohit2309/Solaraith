import {chromium} from 'playwright-core';
import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';

// Only the exact bundle produced from the trusted manifest is served, entirely in memory.
export async function exercise(spec) {
  const browser=await chromium.launch({channel:'chrome',headless:true,chromiumSandbox:true,timeout:15000});
  try {
    const page=await browser.newPage({serviceWorkers:'block'});
    page.setDefaultTimeout(3000);
    const errors=[];
    page.on('pageerror',e=>errors.push(e.name));
    await page.route('**/*',route=>{
      const url=new URL(route.request().url());
      if(url.origin!=='https://studio.invalid'||!/^\/(?:assets\/[\w-]+\.(?:js|css))?$/.test(url.pathname)) {
        errors.push('Unexpected request');
        return route.abort();
      }
      const path=url.pathname==='/'?'index.html':url.pathname.slice(1);
      return route.fulfill({body:readFileSync('dist/'+path),contentType:path.endsWith('.js')?'text/javascript':path.endsWith('.css')?'text/css':'text/html'});
    });
    await page.goto('https://studio.invalid/');
    await page.locator('main h1').first().waitFor();
    assert.equal(await page.locator('nav button').count(),spec.routes.length);
    for(const [index,key] of spec.routes.entries()) {
      await page.locator('nav button').nth(index).click();
      await page.locator('nav button[aria-current]').waitFor();
      assert.ok((await page.locator('main h1').first().innerText()).trim());
      const form=page.locator('form.editor');
      if(await form.count()) {
        for(const input of await form.locator('input').all()) {
          const type=await input.getAttribute('type');
          if(type!=='date') await input.fill(type==='number'?'15':type==='email'?'test@example.test':'Smoke test');
        }
        await form.getByRole('button').first().click();
        await page.getByRole('button',{name:'Edit',exact:true}).first().waitFor();
      }
      if(key==='catalog'&&spec.modules.includes('cart')){
        await page.getByRole('button',{name:'Add to cart'}).first().click();
        await page.getByText('Added to cart',{exact:true}).waitFor();
      }
      if(key==='catalog'&&spec.modules.includes('loans')){
        await page.getByRole('button',{name:'Borrow',exact:true}).first().click();
        await page.getByRole('button',{name:'Return',exact:true}).first().waitFor();
      }
      if(key==='events'||key==='bookings') {
        await page.locator('article button').first().click();
        assert.equal(await page.locator('article button').first().innerText(),'Cancel');
      }
    }
    await page.setViewportSize({width:390,height:844});
    assert.ok(await page.evaluate(()=>document.body.scrollWidth<=innerWidth));
    assert.deepEqual(errors,[]);
  } finally {await browser.close()}
}
