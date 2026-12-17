import assert from 'node:assert/strict';

const actionName=/^(?:add|create|new)(?:\s+[\p{L}\p{N}_-]+){0,4}$/iu;
const submitName=/^(?:save|submit)(?:\s+[\p{L}\p{N}_-]+){0,4}$/iu;
const fieldName=/^(?:(?:enter|add|new|edit)\s+)?(?:[\p{L}\p{N}_-]+\s+)?(?:title|name)(?:\s*[:*])?$/iu;
const searchName=/^(?:search|find)(?:\s+[\p{L}\p{N}_-]+){0,4}$/iu;

async function choose(locators,label) {
  for(const locator of locators) {
    const visible=locator.filter({visible:true});
    const count=await visible.count();
    assert.ok(count<=1,'Ambiguous AIS '+label);
    if(count===1) return visible;
  }
}

export async function aisPrimary(root) {
  const button=await choose([
    root.getByTestId('primary-action'),root.getByRole('button',{name:actionName}),
    root.getByRole('button',{name:submitName})
  ],'primary action');
  assert.ok(button,'Missing AIS primary action');
  return button;
}

export async function aisPrimaryFields(root,primary) {
  const explicit=await choose([root.getByTestId('primary-input')],'primary input');
  if(explicit) return [explicit];
  const form=primary.locator('xpath=ancestor::form[1]');
  if(await form.count()) {
    const required=await form.getByRole('textbox').and(form.locator('[required]')).filter({visible:true}).all();
    if(required.length) return required;
  }
  const scope=await form.count()?form:root;
  const textbox=scope.getByRole('textbox');
  const field=await choose([
    scope.getByRole('textbox',{name:fieldName}),textbox.and(scope.getByPlaceholder(fieldName)),
    ...(scope===form?[textbox]:[])
  ],'primary input');
  return field?[field]:[];
}

export async function aisSearch(root) {
  const search=await choose([
    root.getByTestId('search-input'), root.getByRole('searchbox'),
    root.getByRole('textbox',{name:searchName}),root.getByRole('textbox').and(root.getByPlaceholder(searchName))
  ],'search');
  assert.ok(search,'Missing AIS search input');
  return search;
}
