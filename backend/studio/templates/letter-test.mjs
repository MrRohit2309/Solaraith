// Appended to the trusted registry test for studio-templates/3.
const constrained=e.fields.filter(f=>f.constraints.requireLetter===true);
assert.ok(constrained.length);
for(const f of constrained) {
  assert.equal(f.constraints.type,'text');
  const n=Math.max(1,f.constraints.minLength);
  assert.equal(invalid(f,'品'.repeat(n)),'');
  assert.equal(invalid(f,'4'.repeat(n)),f.error || f.name+' must contain at least one letter.');
  assert.equal(invalid(f,'١'.repeat(n)),f.error || f.name+' must contain at least one letter.');
}
