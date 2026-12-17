import {z} from 'zod';
import {registryRequirement,registryArchitecture} from './registry-review.mjs';
import {validateRegistrySpecification} from './registry.mjs';
import {isDeepStrictEqual} from 'node:util';
import {collection, localPatch, patchSchema, specSchema} from './spec.mjs';
import {foundation, gapMessage, unsupported} from './sage.mjs';

// A deliberately narrow projection onto Records.tsx. The planner is used only
// while drafting requirements. Architecture consumes the approved data below.
const theme = patchSchema.shape.theme.exclude(['keep']);
const navigation = patchSchema.shape.navigation.exclude(['keep']);
const requirements = z.strictObject({
  version:z.literal(1), key:z.uuid(), name:z.string().trim().min(1).max(150),
  purpose:z.string().trim().min(1).max(6000), entity:collection.nullable(),
  functions:z.array(z.strictObject({id:z.string().min(1),label:z.string().min(1).max(200)})),
  operations:z.array(z.enum(['create','read','update','delete'])),
  capabilities:z.array(z.string()), pages:z.array(z.enum(['records-0','dashboard'])),
  storage:z.literal('localStorage/v1'), theme, navigation,
  unsupported:z.array(z.string()), ambiguous:z.array(z.string()),
  provenance:z.literal('NATIVE / deterministic')
});
const unique = values => [...new Set(values)];
const slug = s => s.toLowerCase().replaceAll(' ','-');
const operations = ['create','read','update','delete'];
// Unknown task terms require clarification before an editor can be approved.
const knownTaskTerms=new Set((
  'a an the for my and with including support supports include includes using use should be in on as to of or by '+
  'app application web frontend react typescript browser based localstorage local storage persistence persistent persist data '+
  'task tasks todo do list tracker dashboard overview management manage build make create creation read view edit editing '+
  'add update delete deletion remove complete completed completion tracking track mark done progress crud records '+
  'title description priority status due date owner assignee category notes tags deadline estimate fields field '+
  'search searching filter filters filtered filtering sort sorting navigation sidebar mobile top blue green navy plum clay theme'
).split(' '));
const statuses = ['To do','In progress','Done'];

function describe(draft) {
  const functions = [];
  const add = (id,label) => functions.push({id,label});
  if (draft.entity) {
    add('records','Create, read, edit and delete '+draft.entity.name);
    draft.entity.fields.forEach((field,i)=>add('field-'+i,'Record '+field));
    add('search','Search all fields');
    add('sort','Sort A–Z by '+draft.entity.fields[0]);
    if (draft.entity.states) add('status','Change and filter status: '+draft.entity.states.join(', '));
    if (draft.pages.includes('dashboard')) add('dashboard','Show total records on a dashboard');
    add('storage','Keep records in this browser');
  }
  return requirements.parse({...draft,functions,operations:draft.entity?operations:[],
    capabilities:functions.map(f=>f.id).filter(id=>!id.startsWith('field-'))});
}

function initial({key,name,prompt}) {
  const patch = localPatch(prompt);
  const tasks = /\btasks?\b|\bto[- ]?do\b/i.test(prompt);
  const gaps = unsupported(prompt,false).map(gapMessage);
  const ambiguous = [];
  for (const id of patch.add) if (!['dashboard','board'].includes(id))
    gaps.push('This interactive profile cannot generate the '+id+' module.');
  if (/\b(?:charts?|reminders?|recurring|collaboration|drag and drop|attachments?|notifications?|integrations?|kanban|subtasks?|multi-user)\b/i.test(prompt))
    gaps.push('Only one editable list, status controls, search, sorting and a count dashboard are supported.');
  let entity = null;
  if (tasks) {
    const fields = ['Title','Description','Priority','Status'];
    for (const field of ['Due Date','Owner','Assignee','Category','Notes','Tags','Deadline','Estimate'])
      if (new RegExp('\\b'+field+'s?\\b','i').test(prompt)) fields.push(field);
    entity = {name:'Tasks',fields,states:statuses};
    const scope=prompt.toLowerCase().replace(/\b(?:no|without) (?:a )?(?:backend(?: api)?|(?:external )?database)(?: (?:or|and) (?:external )?database)?\b/g,'');
    const unmatched=unique((scope.match(/[\p{L}\p{N}]+/gu)??[]).filter(word=>!knownTaskTerms.has(word)));
    if (unmatched.length && !gaps.length) ambiguous.push('Clarify unfamiliar task terms or remove them: '+unmatched.join(', ').slice(0,160));
    if (patch.collections.some(c=>!/^tasks?$/i.test(c.name))) ambiguous.push('Choose one collection for this application.');
  } else if (patch.collections.length===1) {
    entity = patch.collections[0];
    // Accept an explicit field list only. Never treat a guessed collection
    // from the broader Rules planner as coverage for a second feature.
    const list=prompt.trim().match(/^(?:track|manage|record) ([\p{L} -]{2,36}) with (?:fields? )?([^.;\n]+)[.]?$/iu);
    const fields=list?.[2].toLowerCase().split(/,|\band\b|&/).map(f=>f.trim()).filter(Boolean);
    if (!list || list[1].toLowerCase()!==entity.name.toLowerCase()
        || !isDeepStrictEqual(fields,entity.fields.map(f=>f.toLowerCase()))
        || fields.some(f=>!/^([\p{L}\p{N}-]+)( [\p{L}\p{N}-]+)?$/u.test(f)
          || /^(add|enable|include|support|send|show|search|filter|sort|build|create)\b/.test(f)))
      ambiguous.push('Use one explicit field list, for example “Track samples with name, quantity and status”. Request other changes separately.');
    if (entity.fields.includes('Status') && !entity.states) entity.states=statuses;
  } else ambiguous.push('Specify one task list or use “Track Samples with name, quantity and status”.');
  if (/\bsort(?:ing|ed)? by (?!title\b)/i.test(prompt) && tasks)
    gaps.push('Tasks can only be sorted A–Z by Title.');
  if (entity && entity.fields.length>8) {
    gaps.push('A record supports at most eight fields.');
    entity=null;
  }
  if (/\bfilter(?:ing|ed|s)?\b/i.test(prompt) && (!entity?.states || /filter(?:ing|ed|s)? (?:tasks? )?by (?!status\b)|filter(?:ing|ed|s)? by status(?:,| and| or) (?:priority|owner|due date|title)|priority filter/i.test(prompt)))
    gaps.push('Only filtering by Status is supported.');
  if (/\b(?:maybe|unsure|not sure|either)\b/i.test(prompt)) ambiguous.push('Choose a definite scope for the record editor.');
  const pages = entity ? ['records-0'] : [];
  if (entity && patch.add.includes('dashboard')) pages.push('dashboard');
  return describe({version:1,key,name,purpose:prompt,entity,pages,storage:'localStorage/v1',
    theme:patch.theme==='keep'?'blue':patch.theme,navigation:patch.navigation==='keep'?'top':patch.navigation,
    unsupported:unique(gaps),ambiguous,provenance:'NATIVE / deterministic'});
}

function edit(draft,feedback) {
  const change = feedback.trim().replace(/[.!]$/,'');
  const field = change.match(/^add (?:an? )?(?:task )?([a-z][a-z0-9 -]{0,35}?) (?:field|column)$/i);
  const color = change.match(/^(?:use|switch to) (?:a )?(blue|green|plum|clay|navy)(?: theme)?$/i);
  const nav = change.match(/^(?:use|switch to) (?:a )?(top|sidebar|mobile)(?: navigation)?$/i);
  const gaps = unsupported(change,false);
  if (gaps.length) draft.unsupported.push(...gaps.map(gapMessage));
  else if (field && /\b(?:and|or|with|optional)\b/i.test(field[1]))
    draft.ambiguous.push('Add one required field per revision.');
  else if (field && draft.entity) {
    const name = field[1].toLowerCase().replace(/\b\w/g,c=>c.toUpperCase());
    if (draft.entity.fields.some(v=>slug(v)===slug(name))) draft.ambiguous.push('That field already exists.');
    else if (draft.entity.fields.length===8) draft.unsupported.push('A record supports at most eight fields.');
    else {
      draft.entity.fields.push(name);
      if (name==='Status') draft.entity.states=statuses;
    }
  } else if (/^add (?:a )?dashboard(?: page)?$/i.test(change)) draft.pages=unique([...draft.pages,'dashboard']);
  else if (color) draft.theme=color[1].toLowerCase();
  else if (nav) draft.navigation=nav[1].toLowerCase();
  else draft.ambiguous.push('Use “Add a Due Date field”, “Add a dashboard”, “Use green” or “Use sidebar”.');
  return describe(draft);
}

export function requirementCandidate(input) {
  const {previous,feedback=''}=input;
  const replacement=feedback.match(/^replace requirements:\s*([\s\S]+)$/i);
  if (replacement) return requirementCandidate({...input,previous:undefined,feedback:'',prompt:replacement[1]});
  if (!previous || previous.version===2) {
    const candidate=registryRequirement(input);
    if (candidate) return candidate;
  }
  if (!previous) return initial(input);
  return edit(requirements.parse(previous),feedback);
}

export function architectureCandidate({approved,previous,feedback=''}) {
  if(approved?.version===2)return registryArchitecture({approved,previous,feedback});
  const req = requirements.parse(approved);
  if (req.unsupported.length || req.ambiguous.length || !req.entity || !isDeepStrictEqual(req,describe(req)))
    throw Error('Invalid approved requirements.');
  // Architectural edits are additive and keep requirement field positions.
  if (previous) {
    const prior = validateApproved(previous,req.key);
    const entity=prior.collections[0];
    if (prior.name!==req.name || prior.purpose!==req.purpose || entity.name!==req.entity.name
        || !isDeepStrictEqual(req.entity.fields,entity.fields.slice(0,req.entity.fields.length))
        || req.pages.some(page=>!prior.routes.includes(page))
        || req.entity.states && !isDeepStrictEqual(req.entity.states,entity.states))
      throw Error('Architecture does not preserve approved requirements.');
    req.entity=entity;
    req.pages=prior.routes;
    req.theme=prior.theme;
    req.navigation=prior.navigation;
  }
  const draft = feedback ? edit(req,feedback) : req;
  if (draft.unsupported.length || draft.ambiguous.length)
    return {issues:[...draft.unsupported,...draft.ambiguous]};
  const spec = {key:req.key,name:req.name,purpose:req.purpose,category:'Workspace',roles:['Visitor'],
    modules:draft.pages.filter(p=>p==='dashboard'),collections:[draft.entity],routes:draft.pages,
    navigation:draft.navigation,theme:draft.theme,storage:req.storage,dependencies:['react','react-dom'],
    criteria:draft.functions.map(f=>f.label),
    limitations:['Browser records only. No server, external database, relationship enforcement or deployment.']};
  spec.sage=foundation(spec,'NATIVE','deterministic',[]);
  return {specification:validateApproved(spec,req.key),capabilities:draft.capabilities};
}

export function validateApproved(value,key) {
  if(value?.sage?.specificationVersion===2)return validateRegistrySpecification(value,key);
  const spec = specSchema.parse(value);
  if (!isDeepStrictEqual(spec,value) || spec.key!==key || spec.sage?.provenance.policy!=='NATIVE'
      || spec.sage.provenance.planning!=='deterministic' || spec.sage.unsupported.length
      || spec.collections.length!==1 || ![[],['dashboard']].some(m=>isDeepStrictEqual(m,spec.modules))
      || !isDeepStrictEqual(spec.routes,['records-0',...spec.modules])
      || !isDeepStrictEqual(spec.dependencies,['react','react-dom'])) throw Error('Invalid approved specification.');
  return spec;
}
