// One value contract for planner defaults, browser submissions and stored rows.
// Empty string represents an absent optional value. False and zero are values.
export type Field = {
  id:string; name:string; required:boolean; default?:string|number|boolean; error?:string;
  constraints: {
    type:'text'|'multiline'|'email'|'phone'|'integer'|'decimal'|'boolean'|'date'|'choice';
    requireLetter?:boolean; minLength?:number; maxLength?:number; min?:number; max?:number; values?:string[];
  }
};

export function invalid(field:Field, value:string):string {
  const c=field.constraints;
  const fail=(reason:string)=>field.error || field.name+' '+reason;
  if (!value) return field.required?fail('is required.'):'';
  if (value!==value.trim()) return fail('must not start or end with whitespace.');
  if (c.type==='boolean') return ['true','false'].includes(value)?'':fail('must be Yes or No.');
  if (c.type==='choice') return c.values?.includes(value)?'':fail('must be one of the available choices.');
  if (c.type==='date') {
    const time=Date.parse(value+'T00:00:00Z');
    return /^\d{4}-\d{2}-\d{2}$/.test(value) && !value.startsWith('0000') && Number.isFinite(time)
      && new Date(time).toISOString().slice(0,10)===value?'':fail('must be a valid calendar date.');
  }
  if (c.type==='integer'||c.type==='decimal') {
    const pattern=c.type==='integer'?/^-?\d+$/:/^-?\d+(\.\d{1,2})?$/;
    if (!pattern.test(value)) return fail(c.type==='integer'?'must be a whole number.':'allows up to two decimal places.');
    if (Number(value)<c.min! || Number(value)>c.max!) return fail('must be between '+c.min+' and '+c.max+'.');
    return '';
  }
  if (value.length<c.minLength! || value.length>c.maxLength!)
    return fail('must contain '+c.minLength+' to '+c.maxLength+' characters.');
  if (c.type!=='multiline' && /[\r\n]/.test(value)) return fail('must be a single line.');
  if (c.type==='text' && c.requireLetter===true && !/\p{L}/u.test(value))
    return fail('must contain at least one letter.');
  if (c.type==='email' && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)) return fail('must be a valid email address.');
  if (c.type==='phone' && (!/^\+?[0-9 ()-]+$/.test(value) || !/^\d{7,15}$/.test(value.replace(/\D/g,''))))
    return fail('must contain 7 to 15 digits.');
  return '';
}

export function initialValue(field:Field) {
  return field.default===undefined?'':String(field.default);
}
