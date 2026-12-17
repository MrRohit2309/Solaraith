import {isDeepStrictEqual} from 'node:util';
import {preset,presetNames} from './presets.mjs';
import {configuration,resolve,specification,registryInput,validateRegistrySpecification} from './registry.mjs';

const aliases=new Map([
  ['task management','tasks'],['inventory management','inventory'],['library management','library'],
  ['student management','students'],['expense tracking','expenses'],['contact management','contacts'],
  ['employee management','employees']
]);
const identity=({key,name,purpose})=>({key,name,purpose});
const options='Choose one preset — '+presetNames.join(', ')+'.';
const split=s=>s.split(',').map(part=>part.trim());
const fieldKey=s=>s.toLowerCase();
const parse=s=>{
  try {return JSON.parse(s);} catch {throw Error('Use valid JSON for the configuration.');}
};
const message=e=>e instanceof Error && e.name==='Error'?e.message:'Invalid registry configuration. Check field names, types and limits.';

function draft(info,request) {
  const r=resolve(request);
  return {...identity(info),version:2,registry:r.registry,entity:r.entity,functions:r.functions,
    operations:r.entity.operations,capabilities:r.functions.map(f=>f.id),pages:r.pages,
    navigation:r.navigation,theme:r.theme,storage:r.storage,unsupported:[],ambiguous:[],
    provenance:'NATIVE / deterministic'};
}

// Changes are explicit. Preserve existing IDs and positions. Never regenerate
// an approved request from the prompt or load a preset when applying an edit.
function edit(input,feedback) {
  const entries=Object.fromEntries(structuredClone(input.capabilities).map(c=>[c.id,c.config]));
  const fields=entries.forms.fields;
  const find=name=>{
    const f=fields.find(f=>fieldKey(f.name)===fieldKey(name));
    if(!f)throw Error('Select an existing field by name.');
    return f;
  };
  const change=feedback.trim().replace(/\.$/,'');
  let m;
  if ((m=change.match(/^(search|sort|filter) by (.+)$/i))) {
    entries[m[1].toLowerCase()]={fields:split(m[2]).map(name=>find(name).id)};
  } else if ((m=change.match(/^set (.+?) choices:\s*(.+)$/i))) {
    const f=find(m[1]),values=split(m[2]);
    f.constraints={type:'choice',values};
    if(!values.includes(f.default)) f.default=values[0];
  } else if ((m=change.match(/^add (?:an? )?([\w -]+) field$/i))) {
    fields.push({id:'records-0-f'+fields.length,name:m[1],required:true,constraints:{type:'text',minLength:1,maxLength:120}});
  } else if ((m=change.match(/^use (blue|green|plum|clay|navy|sidebar|mobile|top)$/i))) {
    const value=m[1].toLowerCase();
    entries.navigation[['top','sidebar','mobile'].includes(value)?'navigation':'theme']=value;
  } else if ((m=change.match(/^field:\s*(.+)$/is))) {
    const f=parse(m[1]);
    const i=fields.findIndex(old=>old.id===f?.id);
    if(i<0) fields.push(f);
    else {
      if(fields[i].name!==f.name)throw Error('An existing field must keep its name and ID.');
      fields[i]=f;
    }
  } else if ((m=change.match(/^configure:\s*(.+)$/is))) {
    const changes=parse(m[1]);
    if(!changes || typeof changes!=='object'|| Array.isArray(changes) || !Object.keys(changes).length)
      throw Error('Specify capability settings in a JSON object.');
    for(const [id,config] of Object.entries(changes)){
      if(!['search','filter','sort','status','dashboard','navigation'].includes(id))
        throw Error('Only search, filter, sort, status, dashboard and navigation are configurable here.');
      if(config===null) delete entries[id];
      else entries[id]=config;
    }
  } else {
    let name='SKU';
    for(let n=2;fields.some(f=>fieldKey(f.name)===fieldKey(name));n++)name='SKU '+n;
    const example=fields.length<8
      ? 'Field: '+JSON.stringify({id:'records-0-f'+fields.length,name,required:false,
          constraints:{type:'text',minLength:1,maxLength:120}})
      : 'Use '+(entries.navigation.theme==='navy'?'blue':'navy');
    const hint=fields.length<8?'For optional text, choose an unused name.':'All eight field slots are in use.';
    throw Error('Unsupported change. Submit one structured command. '+hint+' Example: '+example);
  }
  const next=resolve(configuration(entries)).registry;
  if(isDeepStrictEqual(input,next))throw Error('That configuration is already present.');
  return next;
}

export function registryRequirement({key,name,prompt,previous,feedback=''}) {
  const text=prompt.trim();
  const alias=aliases.get(text.toLowerCase().replace(/\.$/,''));
  if (!previous && !alias && !/^(preset|registry)\s*:/i.test(text))return null;
  const info=previous?identity(previous):{key,name,purpose:text};
  try {
    if(previous) {
      if(!previous.registry)throw Error('Use “Replace requirements: Preset: tasks” with a supported preset.');
      return draft(info,edit(previous.registry,feedback));
    }
    if(/^registry\s*:/i.test(text))return draft(info,parse(text.slice(text.indexOf(':')+1)));
    const [,selection,changes]=text.match(/^preset\s*:\s*([^\n]+)(?:\n([\s\S]+))?$/i)??[];
    const domain=alias??selection?.trim().toLowerCase();
    if(!presetNames.includes(domain))throw Error(options);
    let request=preset(domain);
    if(changes)for(const line of changes.split('\n').map(s=>s.trim()).filter(Boolean))request=edit(request,line);
    return draft(info,request);
  } catch(e) {
    const base=previous??{...info,version:2,functions:[],capabilities:[],operations:[],pages:[],provenance:'NATIVE / deterministic'};
    return {...base,unsupported:[message(e)],ambiguous:[]};
  }
}

export function registryArchitecture({approved,previous,feedback=''}) {
  const info=identity(approved);
  if(!isDeepStrictEqual(approved,draft(info,approved.registry)))throw Error('Invalid approved requirement.');
  let request=approved.registry;
  if(previous) {
    const prior=validateRegistrySpecification(previous,approved.key);
    const entity=prior.sage.entities[0];
    if(!isDeepStrictEqual(identity(prior),info) || entity.name!==approved.entity.name ||
      approved.entity.fields.some((f,i)=>f.id!==entity.fields[i]?.id || f.name!==entity.fields[i]?.name))
      throw Error('Incompatible architecture revision.');
    request=registryInput(prior.sage);
  }
  if(feedback) {
    try {request=edit(request,feedback);}catch(e){return {issues:[message(e)]};}
  }
  const spec=specification(info,request);
  return {specification:spec,capabilities:spec.sage.capabilities.map(c=>c.id)};
}
