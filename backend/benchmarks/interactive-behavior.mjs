// Called only inside the existing network-blocked Chrome runner. No model-generated selectors.
import assert from 'node:assert/strict';

export async function exercise(page,scenario) {
  const [initial,edited,invalid,total]={
    tasks:[false,true,null,1],library:[false,true,null,1],
    inventory:['3','5','-1',5],expenses:['4','8','0',8],
    contacts:['one@example.test','two@example.test','bad',1],
  }[scenario];
  const id=name=>page.getByTestId(name);
  const row=id('row'), search=page.locator('input[type=search]');
  async function fill(value) {
    if(typeof value==='boolean')await id('second').setChecked(value);
    else await id('second').fill(value);
  }
  async function count(n) {
    await page.waitForFunction(n=>document.querySelectorAll('[data-testid=row]').length===n,n);
  }
  await count(0);
  await id('primary-action').click();
  await fill(initial);
  await id('save').click();
  assert.equal(await row.count(),0);
  await id('first').fill('Zeta');
  if(invalid!==null) {
    await fill(invalid);
    await id('save').click();
    assert.equal(await row.count(),0);
    await fill(initial);
  }
  await id('save').click();
  await count(1);
  assert.match(await row.innerText(),/Zeta/);
  await row.getByTestId('edit').click();
  await id('first').fill('Alpha');
  await fill(edited);
  await id('save').click();
  await row.filter({hasText:'Alpha'}).waitFor();
  await page.reload();
  await row.filter({hasText:'Alpha'}).waitFor();
  assert.equal(Number(await id('total').innerText()),total);
  await search.fill('Zeta');
  await count(0);
  await search.fill('Alpha');
  await count(1);
  await search.clear();
  await row.getByTestId('edit').click();
  if(typeof edited==='boolean')assert.equal(await id('second').isChecked(),edited);
  else assert.equal(await id('second').inputValue(),edited);
  await id('save').click();
  await row.getByTestId('delete').click();
  await count(0);
  await page.reload();
  await id('primary-action').waitFor();
  assert.equal(await row.count(),0);
  assert.equal(Number(await id('total').innerText()),0);
}
