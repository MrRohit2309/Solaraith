import {chromium} from 'playwright-core';
import {readFileSync} from 'node:fs';
import assert from 'node:assert/strict';

async function fillRequired(form,fields) {
  for(const f of fields) {
    if(!f.required || f.default!==undefined)continue;
    const control=form.getByLabel(f.name,{exact:true});
    const c=f.constraints;
    const n=Math.max(c.minLength??0,1);
    switch(c.type) {
      case 'choice': await control.selectOption(c.values[0]);break;
      case 'boolean': await control.selectOption('false');break;
      case 'integer': case 'decimal': await control.fill(String(c.min));break;
      case 'date': await control.fill('2026-01-31');break;
      case 'phone': await control.fill('1234567'.padEnd(n,'-'));break;
      case 'email': await control.fill('a@b.c'.padEnd(n,'d'));break;
      default: await control.fill('X'.repeat(n));
    }
  }
}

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
        if(spec.sage?.specificationVersion===2)await fillRequired(form,spec.sage.entities[0].fields);
        else for(const input of await form.locator('input').all()) {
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
