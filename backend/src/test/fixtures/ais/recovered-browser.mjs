import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {join} from 'node:path';
import {chromium} from 'playwright-core';
import {aisPrimary,aisPrimaryFields} from '../../../../studio/ais-browser-controls.mjs';

const [dir,expected]=process.argv.slice(2);
const browser=await chromium.launch({channel:'chrome',headless:true,chromiumSandbox:true,timeout:15000});
try {
  const context=await browser.newContext({serviceWorkers:'block',acceptDownloads:false});
  const errors=[];
  await context.route('**/*',route=>{
    const url=new URL(route.request().url());
    if(url.origin!=='https://ais-recovered.invalid'||!/^\/(?:assets\/[\w-]+\.(?:js|css))?$/.test(url.pathname)) {
      errors.push('unexpected request');
      return route.abort();
    }
    const name=url.pathname==='/'?'index.html':url.pathname.slice(1);
    return route.fulfill({body:readFileSync(join(dir,name)),contentType:name.endsWith('.js')?'text/javascript':
      name.endsWith('.css')?'text/css':'text/html',
      headers:{'Content-Security-Policy':"default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; base-uri 'none'; form-action 'none'"}});
  });
  const page=await context.newPage();
  page.setDefaultTimeout(4000);
  page.on('pageerror',()=>errors.push('runtime error'));
  await page.goto('https://ais-recovered.invalid/');
  const root=page.locator('#root');
  await root.locator('>*').first().waitFor();
  let primary=await aisPrimary(root);
  const [input]=await aisPrimaryFields(root,primary);
  assert.ok(input);
  await input.fill('Recovered task');
  await primary.click();
  const row=root.getByRole('listitem');
  await row.getByText('Recovered task',{exact:true}).waitFor();
  await page.reload();
  await row.getByText('Recovered task',{exact:true}).waitFor();
  await row.getByRole('button',{name:'Edit',exact:true}).click();
  let title='Recovered task';
  if(expected==='original') {
    assert.equal(await row.getByRole('textbox').count(),0);
    assert.equal(await row.getByRole('button',{name:'Save',exact:true}).count(),0);
    console.log('Original defect confirmed: Edit exposes neither a title editor nor a Save control.');
  } else {
    await row.getByRole('textbox',{name:'Edit title',exact:true}).fill('Renamed task');
    await row.getByRole('button',{name:'Save',exact:true}).click();
    title='Renamed task';
  }
  await row.getByText(title,{exact:true}).waitFor();
  await row.getByRole('button',{name:'Complete',exact:true}).click();
  if(expected==='repaired') await root.getByText('Completed: 1',{exact:true}).waitFor();
  else await row.locator('.completed').waitFor();
  await page.reload();
  await row.getByText(title,{exact:true}).waitFor();
  if(expected==='repaired') await row.getByRole('button',{name:'Undo completion',exact:true}).waitFor();
  else await row.locator('.completed').waitFor();
  await row.getByRole('button',{name:'Delete',exact:true}).click();
  await row.waitFor({state:'detached'});
  await page.reload();
  await root.getByRole('heading',{name:'Task Manager',exact:true}).waitFor();
  assert.equal(await row.count(),0);
  assert.deepEqual(errors,[]);
  await root.evaluate(element=>{
    const duplicate=document.createElement('button');
    duplicate.textContent='Add Task';
    element.append(duplicate);
  });
  await assert.rejects(aisPrimary(root),/Ambiguous AIS primary action/);
  await root.getByRole('button',{name:'Add Task',exact:true}).last().evaluate(button=>{
    button.setAttribute('data-testid','primary-action');
  });
  assert.equal(await (await aisPrimary(root)).getAttribute('data-testid'),'primary-action');
  console.log(expected+' create, completion, deletion and persistence passed'+(expected==='repaired'?', including edit.':'.'));
} finally {await browser.close();}
