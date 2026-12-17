import {z} from 'zod';
import {isDeepStrictEqual} from 'node:util';
import {invalid,initialValue} from './templates/fields-v3.ts';

export const registryVersion=1;
export const registryGenerator='studio-templates/2';
export const semanticGenerator='studio-templates/3';
const label=z.string().min(1).max(60).regex(/^[\p{L}\p{N}][\p{L}\p{N} .()'-]*$/u).refine(v=>v===v.trim());
const distinct=list=>new Set(list.map(s=>s.toLowerCase())).size===list.length;
const id=z.string().regex(/^records-0-f[0-7]$/);
const selections=z.array(id).min(1).max(8).refine(distinct);
const choices=z.array(label).min(2).max(12).refine(distinct);
const number=z.number().min(-1e9).max(1e9);
const lengths={minLength:z.int().min(0),maxLength:z.int().min(1).max(2000)};
const constraints=z.discriminatedUnion('type',[
  z.strictObject({type:z.literal('text'),...lengths,requireLetter:z.boolean().optional()}),
  ...['email','multiline','phone'].map(type=>z.strictObject({type:z.literal(type),...lengths})),
  ...['integer','decimal'].map(type=>z.strictObject({type:z.literal(type),min:number,max:number})),
  z.strictObject({type:z.literal('choice'),values:choices}),
  z.strictObject({type:z.literal('boolean')}),z.strictObject({type:z.literal('date')})
]);
export const fieldSchema=z.strictObject({
  id,name:label,required:z.boolean(),constraints,
  default:z.union([z.string().min(1),z.number(),z.boolean()]).optional(),
  error:z.string().trim().min(1).max(160).optional()
}).refine(f=>{
  const c=f.constraints;
  if (c.minLength>c.maxLength) return false;
  if (c.type==='email' && c.maxLength<5 || c.type==='phone' && c.maxLength<7) return false;
  const numeric=['integer','decimal'].includes(c.type);
  if (numeric && (c.min>c.max || [c.min,c.max].some(n=>invalid(f,String(n))))) return false;
  if (f.default===undefined) return true;
  const kind=numeric?'number':c.type==='boolean'?'boolean':'string';
  return typeof f.default===kind && !invalid(f,initialValue(f));
},'Check the field limits and default value.');

const empty=z.strictObject({});
const byField=z.strictObject({fields:selections});
const presentation=z.strictObject({
  navigation:z.enum(['top','sidebar','mobile']),theme:z.enum(['blue','navy','plum','green','clay'])
});
function capability(id,name,description,schema,dependencies,validation,runtime='browser') {
  return Object.freeze({id,version:1,name,description,schema,dependencies,validation,runtime,
    compiler:registryGenerator,compilers:Object.freeze([registryGenerator,semanticGenerator]),supported:true});
}

// This order is also the canonical dependency order for the approved contract.
export const registry=Object.freeze([
  capability('records','Collection','One editable record collection',z.strictObject({name:label}),[],'Use one collection.'),
  capability('validation','Field validation','Check values before saving',empty,['records'],'Validation is always enabled.'),
  capability('forms','Typed form','Render required and optional fields',
    z.strictObject({fields:z.array(fieldSchema).min(1).max(8)}),['validation'],'Use 1–8 distinct fields, valid constraints and defaults.'),
  capability('read','Read','List saved records',empty,['records'],'The record list is required.'),
  capability('create','Create','Add a validated record',empty,['read','forms'],'Requires a validated form.'),
  capability('update','Update','Edit an existing record',empty,['read','forms'],'Requires a validated form.'),
  capability('delete','Delete','Confirm removal of a record',empty,['read'],'Deletion requires confirmation.'),
  capability('storage','Browser persistence','Save records on this device',
    z.strictObject({strategy:z.literal('localStorage/v1')}),['records'],'Only browser localStorage is supported.','localStorage'),
  capability('navigation','Navigation','Move between the collection and overview',presentation,['read'],
    'Choose top, sidebar or mobile navigation and a supported theme.'),
  capability('search','Search','Match text in selected fields',byField,['read'],'Select existing fields once each.'),
  capability('filter','Filter','Match selected choices or Yes/No values',byField,['read'],'Filter only choice or boolean fields.'),
  capability('sort','Sort','Order by a selected field',byField,['read'],'Select existing fields once each.'),
  capability('status','Status tracking','Change a record’s status directly',z.strictObject({field:id}),['update'],
    'Status must reference a required choice field.'),
  capability('dashboard','Overview','Count records and optionally sum a number or count each status',
    z.strictObject({count:z.literal(true),sum:id.optional(),groupBy:id.optional()}),['read'],
    'Enable the count. Sum a numeric field or group by the configured status.')
]);
const definitions=new Map(registry.map(d=>[d.id,d]));
const required=['records','forms','validation','create','read','update','delete','navigation','storage'];
const envelope=z.strictObject({id:z.string(),version:z.literal(1),config:z.unknown()});
const request=z.strictObject({registryVersion:z.literal(registryVersion),capabilities:z.array(envelope).max(registry.length)});
export function configuration(entries) {
  return {registryVersion,capabilities:Object.entries(entries).map(([id,config])=>({id,version:1,config}))};
}
const ensure=(ok,message)=>{if(!ok)throw Error(message);};

export function resolve(input) {
  ensure(request.safeParse(input).success,'Unsupported registry version, capability version or request format.');
  const configs=new Map();
  for(const {id,config} of input.capabilities) {
    const def=definitions.get(id);
    ensure(def?.supported,'Unknown or unsupported capability.');
    ensure(!configs.has(id),'Duplicate capability '+id+'.');
    const parsed=def.schema.safeParse(config);
    ensure(parsed.success && isDeepStrictEqual(config,parsed.data),def.name+' — '+def.validation);
    configs.set(id,config);
  }
  const selected=registry.filter(def=>configs.has(def.id));
  for(const def of selected) for(const dependency of def.dependencies)
    ensure(configs.has(dependency),def.name+' requires '+dependency+'.');
  for(const id of required) ensure(configs.has(id),'The browser editor requires '+id+'.');
  const capabilities=selected.map(({id,version})=>({id,version,config:configs.get(id)}));
  const c=Object.fromEntries(configs);
  const fields=c.forms.fields;
  ensure(distinct(fields.map(f=>f.name)) && fields.every((f,i)=>f.id==='records-0-f'+i),
    'Use distinct field names and stable field slots.');
  ensure(fields[0].required,'The record heading must be required.');
  const field=id=>fields.find(f=>f.id===id);
  for(const key of ['search','sort','filter']) for(const ref of c[key]?.fields??[])
    ensure(field(ref),'Missing field in '+key+'.');
  for(const ref of c.filter?.fields??[]) ensure(['choice','boolean'].includes(field(ref).constraints.type),definitions.get('filter').validation);
  if(c.status) ensure(field(c.status.field)?.required && field(c.status.field).constraints.type==='choice',definitions.get('status').validation);
  if(c.dashboard?.sum) ensure(['decimal','integer'].includes(field(c.dashboard.sum)?.constraints.type),definitions.get('dashboard').validation);
  if(c.dashboard?.groupBy) ensure(c.dashboard.groupBy===c.status?.field,'Dashboard grouping requires the configured status field.');
  const entity={id:'records-0',name:c.records.name,fields,operations:['create','read','update','delete'],
    search:c.search?.fields??[],filter:c.filter?.fields??[],sort:c.sort?.fields??[]};
  const functions=selected.map(({id,name,description})=>{
    const refs=configs.get(id).fields;
    const labels=['search','filter','sort'].includes(id)?refs.map(k=>field(k).name):[];
    if(id==='status') labels.push(field(c.status.field).name);
    if(id==='dashboard'){
      labels.push('record count');
      if(c.dashboard.sum)labels.push('sum of '+field(c.dashboard.sum).name);
      if(c.dashboard.groupBy)labels.push('counts by '+field(c.dashboard.groupBy).name);
    }
    return {id,label:labels.length?name+' · '+labels.join(', '):description};
  });
  return {entity,functions,registry: {registryVersion,capabilities},...c.navigation,
    storage:c.storage.strategy,pages:['records-0',...(c.dashboard?['dashboard']:[])]};
}

const identity=z.strictObject({key:z.uuid(),name:z.string().min(1).max(150),purpose:z.string().min(1).max(6000)});
export function specification(identityInput,input) {
  const info=identity.parse(identityInput);
  const r=resolve(input);
  const e=r.entity;
  // Never upgrade a saved contract on restore. Only an enabled rule needs v3.
  const generatorVersion=e.fields.some(f=>f.constraints.requireLetter===true)?semanticGenerator:registryGenerator;
  const sage={specificationVersion:2,generatorVersion,...r.registry,
    entities:[e],relationships:[],unsupported:[],
    pages:r.pages.map(id=>({id,route:'#'+id,...(id===e.id?{entity:id}:{})})),
    provenance:{policy:'NATIVE',planning:'deterministic',source:'deterministic'}};
  return {...info,category:'Workspace',roles:['Visitor'],modules:r.pages.slice(1),routes:r.pages,
    collections:[{name:e.name,fields:e.fields.map(f=>f.name)}],theme:r.theme,navigation:r.navigation,
    storage:r.storage,dependencies:['react','react-dom'],criteria:r.functions.map(f=>f.label),
    limitations:['One browser-local collection. No server, relationships, external database or deployment.'],sage};
}

export function registryInput({registryVersion,capabilities}) {return {registryVersion,capabilities};}
export function validateRegistrySpecification(value,key) {
  const expected=specification({key,name:value.name,purpose:value.purpose},registryInput(value.sage));
  ensure(isDeepStrictEqual(value,expected),'The approved specification does not match its registry configuration.');
  return value;
}
