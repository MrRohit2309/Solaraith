import {z} from 'zod';

// Version one extends Studio's existing identity, modules, storage, theme and navigation.
// IDs are scoped to the project. Records.tsx persists fields in immutable array slots.
const id = z.string().regex(/^[a-z][a-z0-9-]{0,63}$/);
const label = z.string().trim().min(1).max(60);
const ids = z.array(id).refine(values => new Set(values).size === values.length);
const field = z.strictObject({
  id, name:label, required:z.boolean(),
  constraints:z.discriminatedUnion('type', [
    z.strictObject({type:z.literal('text'), maxLength:z.int().positive()}),
    z.strictObject({type:z.literal('email'), maxLength:z.int().positive()}),
    z.strictObject({type:z.literal('date')}),
    z.strictObject({type:z.literal('number'), min:z.number(), max:z.number(), step:z.number().positive()})
      .refine(v => v.min <= v.max),
    z.strictObject({type:z.literal('choice'), values:z.array(label).min(2)})
  ])
});
const entity = z.strictObject({
  id, name:label, fields:z.array(field).min(1).max(8),
  operations:z.array(z.enum(['create','read','update','delete'])).min(1),
  search:ids, filter:ids, sort:ids
}).refine(e => {
  const fields = new Set(e.fields.map(f => f.id));
  return fields.size === e.fields.length && [...e.search,...e.filter,...e.sort].every(key => fields.has(key));
});
const relationship = z.strictObject({
  from:id, field:id, to:id, cardinality:z.enum(['one-to-one','many-to-one'])
});

// These are gaps in the current templates. Never treat an AI proposal as proof of support.
const gaps = {
  authentication: [/\b(?:auth(?:entication)?|log[ -]?in|sign[ -]?(?:in|up)|oauth|sso|user accounts?)\b/i, 'Authentication is unavailable.'],
  payments: [/\b(?:payments?|stripe|paypal|razorpay)\b/i, 'Real payments are unavailable. Checkout is simulated.'],
  server: [/\b(?:back[ -]?end|server(?:-side)?|postgres(?:ql)?|mysql|mongodb|cloud sync|rest(?:ful)? apis?|database|real[ -]?time (?:sync|collaboration))\b/i, 'Server storage and APIs are unavailable. Data stays in this browser.'],
  hosting: [/\b(?:deploy(?:ment)?|cloud hosting)\b/i, 'Hosting and deployment are unavailable.'],
  uploads: [/\b(?:file uploads?|upload (?:files?|photos?|images?))\b/i, 'File uploads are unavailable.'],
  messaging: [/\b(?:send emails?|email (?:delivery|alerts?|reminders?|notifications?)|sms|push notifications?)\b/i, 'Message delivery is unavailable.'],
  overdue: [/\boverdue\b/i, 'Automatic overdue indicators and statistics are unavailable.'],
  relationships: [/\b(?:foreign keys?|one-to-many|many-to-one|many-to-many|linked records?)\b/i, 'Relational constraints are unavailable.'],
  export: [/\b(?:csv|pdf|excel)\b/i, 'CSV, PDF and spreadsheet exports are unavailable.'],
  unknown: [null, 'No specific capability matched. A generic record editor was inferred.']
};

export function unsupported(prompt, inferred) {
  const clauses = prompt.split(/[.;\n]|\bbut\b/i);
  return Object.entries(gaps).filter(([, [pattern]]) => pattern
    ? clauses.some(part => {
        const match = pattern.exec(part);
        return match && !/\b(?:no|without|exclude|avoid|do not (?:add|include))\s+(?:[\w,-]+\s+){0,6}$/i.test(part.slice(0,match.index))
          && !/^\s+(?:is |are )?not (?:needed|required)/i.test(part.slice(match.index+match[0].length));
      })
    : inferred).map(([code]) => code);
}

export function gapMessage(code) {
  return gaps[code][1];
}

export const sageSchema = z.strictObject({
  specificationVersion:z.literal(1), generatorVersion:z.literal('studio-templates/1'),
  entities:z.array(entity).max(14), relationships:z.array(relationship),
  pages:z.array(z.strictObject({id, route:z.string().regex(/^#[a-z][a-z0-9-]*$/), entity:id.optional()})).min(1),
  unsupported:z.array(z.enum(Object.keys(gaps))),
  provenance:z.strictObject({
    policy:z.enum(['NATIVE','HYBRID','ADVANCED']),
    planning:z.enum(['deterministic','ollama','openai-compatible']),
    source:z.literal('deterministic')
  })
}).refine(spec => {
  const entities = new Map(spec.entities.map(e => [e.id,e]));
  const {policy,planning} = spec.provenance;
  return !(policy === 'NATIVE' && planning === 'openai-compatible')
    && entities.size === spec.entities.length
    && new Set(spec.pages.map(p => p.id)).size === spec.pages.length
    && spec.pages.every(p => p.route === '#'+p.id && (!p.entity || entities.has(p.entity)))
    && spec.relationships.every(r => entities.has(r.to) && entities.get(r.from)?.fields.some(f => f.id === r.field));
});

// Mirror the actual form controls in templates/Records.tsx. No constraints inferred
// from a prompt are advertised unless the existing template already enforces them.
function constraints(name, choices) {
  if (choices) return {type:'choice', values:choices};
  if (/date|deadline/i.test(name)) return {type:'date'};
  if (/^(Amount|Quantity|Cost|Price|Stock|Count|Hours|Distance|Weight|Score|Units)$/i.test(name))
    return {type:'number',min:name==='Amount'?0.01:0,max:1000000000,step:['Quantity','Stock','Count'].includes(name)?1:0.01};
  return {type:/^email$/i.test(name)?'email':'text',maxLength:120};
}

function records(id, name, labels, choices = {}) {
  const fields = labels.map((name,i) => ({
    id:id+'-f'+i, name, required:true, constraints:constraints(name,Object.hasOwn(choices,name)?choices[name]:null)
  }));
  return {id,name,fields,operations:['create','read','update','delete'],
    search:fields.map(f => f.id), sort:[fields[0].id],
    filter:fields.filter(f => f.constraints.type==='choice' || id==='ledger' && f.name==='Date').map(f => f.id)};
}

export function foundation(spec, policy, planning, unsupported) {
  const entities = [];
  if (spec.modules.includes('board')) entities.push(records('board','Tasks',['Task','Priority','Deadline','Status'],
    {Priority:['Medium','High','Low'],Status:['To do','In progress','Done']}));
  if (spec.modules.includes('ledger')) entities.push(records('ledger','Transactions',['Description','Type','Amount','Category','Date'],
    {Type:['Expense','Income']}));
  spec.collections.forEach((c,i) => entities.push(records('records-'+i,c.name,c.fields,c.states?{Status:c.states}:{})));
  const pages = spec.routes.map(id => ({id,route:'#'+id,...(entities.some(e=>e.id===id)?{entity:id}:{})}));
  return {specificationVersion:1,generatorVersion:'studio-templates/1',entities,relationships:[],pages,unsupported,
    provenance:{policy,planning,source:'deterministic'}};
}
