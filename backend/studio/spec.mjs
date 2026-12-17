import { z } from 'zod';
import {validateRegistrySpecification} from './registry.mjs';
import {isDeepStrictEqual} from 'node:util';
import {foundation, gapMessage, sageSchema, unsupported} from './sage.mjs';

export const modules = ['catalog', 'cart', 'wishlist', 'loans', 'reservations', 'bookings', 'ledger', 'budget', 'board', 'profile', 'contact', 'menu', 'events', 'orders', 'dashboard'];
const label = z.string().trim().min(1).max(60).regex(/^[\p{L}\p{N} &.,'’()-]+$/u);
export const collection = z.strictObject({ name: label, fields: z.array(label).min(1).max(8),
  states: z.array(label).min(2).max(10).optional()
}).refine(c=>new Set(c.fields).size===c.fields.length && (!c.states || c.fields.includes('Status')));
export const patchSchema = z.strictObject({
  add: z.array(z.enum(modules)).max(16), collections: z.array(collection).max(8),
  theme: z.enum(['blue', 'navy', 'green', 'plum', 'clay', 'keep']),
  navigation: z.enum(['top', 'sidebar', 'mobile', 'keep'])
});
export const specSchema = z.strictObject({
  name: z.string().trim().min(1).max(150), key: z.uuid(), modules: z.array(z.enum(modules)).max(16),
  theme: patchSchema.shape.theme.exclude(['keep']), navigation: patchSchema.shape.navigation.exclude(['keep']),
  collections: z.array(collection).max(12), category: label, roles: z.array(label), purpose: z.string().max(6000),
  criteria: z.array(z.string()), limitations: z.array(z.string()), routes: z.array(z.string()),
  storage: z.literal('localStorage/v1'), dependencies: z.array(z.string()),
  sage: sageSchema.optional()
}).refine(spec => {
  if (!spec.sage) return true;
  // Stored metadata must agree with the template's actual routes and field slots.
  const {provenance,unsupported} = spec.sage;
  const expected = foundation(spec,provenance.policy,provenance.planning,unsupported);
  return isDeepStrictEqual(spec.sage,expected);
});
const title = s => s.trim().replace(/\b\w/g, x => x.toUpperCase());
const unique = values => [...new Set(values)];
const categories = [
  [/bookstore|book shop/, 'Books'], [/restaurant|food|café|cafe/, 'Dining'],
  [/clothing|apparel|fashion/, 'Fashion'], [/library|borrow/, 'Library'],
  [/commerce|shop|product|store/, 'Shop'], [/appointment|clinic|patient|hospital/, 'Appointments'],
  [/event|registration/, 'Events'], [/budget|expense|finance|income/, 'Finance'],
  [/portfolio/, 'Portfolio'], [/kanban|task/, 'Tasks'], [/bookings?|slots?/, 'Bookings']
];

export function localPatch(prompt, previous) {
  const text = prompt.toLowerCase();
  const stateList = text.match(/(?:statuses|stages|states)\s*(?:are|:)?\s+([^.;\n]+)/)?.[1];
  const states = stateList && unique(stateList.split(/,| and | then | → | -> /).map(v=>title(v.replace(/^and /,''))).filter(Boolean));
  const add = [], collections = [];
  const want = (regex, ...ids) => { if (regex.test(text)) add.push(...ids); };
  want(/shopping|e-?commerce|storefront|bookstore|checkout|\bcart\b|online store|online shop|product (?:catalog|filter)/, 'catalog','cart','orders');
  want(/wish\s*list|favou?rites/, 'wishlist');
  want(/library|borrow|lending|loans?\b/, 'catalog','loans');
  want(/reservations?|reserve\b/, previous?.modules.includes('loans') || add.includes('loans') ? 'reservations' : 'bookings');
  want(/restaurant|food menu|café|cafe/, 'menu');
  want(/booking|appointment|time slots?|schedule a/, 'bookings');
  want(/events?\b/, 'events');
  want(/expense|income|transaction|finance|spending/, 'ledger');
  want(/budget/, 'budget');
  want(/kanban|tasks?\b|project management|to.do list/, 'board');
  want(/portfolio|my experience|personal website/, 'profile');
  want(/contact form|portfolio|contact page/, 'contact');
  want(/dashboard|analytics|summary page/, 'dashboard');
  for (const [pattern, name, fields] of [
    [/inventory|stock management/, 'Inventory', ['Item','Quantity','Location']],
    [/patient records?/, 'Patients', ['Alias','Visit date','Department']],
    [/\bcrm\b|customer relationship/, 'Contacts', ['Company','Contact','Stage']],
    [/attendance/, 'Attendance', ['Name','Date','Status']],
    [/employee|\bhr\b/, 'Employees', ['Name','Team','Role']],
    [/student registration|student records/, 'Students', ['Name','Course','Year']],
    [/course|learning management/, 'Courses', ['Title','Instructor','Progress']],
    [/travel|itinerary/, 'Trips', ['Destination','Date','Notes']],
    [/social (network|platform)|posts feed/, 'Posts', ['Author','Message']]
  ]) if (pattern.test(text)) collections.push({name,fields});
  // Open-ended entity and field extraction is independent of the capability vocabulary.
  const matches = text.matchAll(/(?:track(?:ing)?|manage|log|add|record|organize|create) (?:a |an |new )?([\p{L} -]{2,36}?) (?:with (?:fields? )?|fields?[: ]+)([^.;\n]+)/gu);
  for (const [,entity, list] of matches) {
    if (/\b(application|platform|app|website|tracker|system|portfolio|dashboard|board|page|store)\b/.test(entity)) continue;
    const fields = list.split(/,| and | & /).map(f => title(f.replace(/^and /,''))).filter(Boolean);
    if (fields.length && fields.every(f => label.safeParse(f).success)) {
      const name=title(entity);
      const explicit={name,fields:unique(fields)};
      const index=collections.findIndex(c=>c.name===name);
      if(index<0) collections.push(explicit); else collections[index]=explicit;
    }
  }
  const page = text.match(/\badd (?:a |an )?(?:new )?([\p{L} -]{2,32}?) (?:page|form)\b/u);
  if (page && !add.length && !collections.length) collections.push({name:title(page[1]),fields:['Name','Details','Status']});
  const theme = /dark(?: blue)?|navy|midnight/.test(text) ? 'navy' : /green|emerald|teal/.test(text) ? 'green'
    : /purple|violet|plum/.test(text) ? 'plum' : /orange|terracotta|clay/.test(text) ? 'clay' : /blue/.test(text) ? 'blue' : 'keep';
  const navigation = /mobile (?:navigation|menu|layout)|hamburger/.test(text) ? 'mobile'
    : /top nav/.test(text) ? 'top' : /sidebar/.test(text) ? 'sidebar' : 'keep';
  if(states) for(const c of collections) {
    if (!c.fields.includes('Status')) c.fields.push('Status');
    c.states=states;
  }
  return {add,collections,theme,navigation};
}

export function plan({name,key,prompt,previous,proposal,restore=false,policy,planner}) {
  if (previous?.sage?.specificationVersion===2) {
    if(!restore)throw Error('Registry releases require an approved revision.');
    return validateRegistrySpecification(previous,key);
  }
  const prev = previous ? specSchema.parse(previous) : null;
  if (prev && prev.key !== key) throw Error('Invalid project specification.');
  if(restore) {
    if(!prev) throw Error('Invalid restore specification.');
    return prev;
  }
  // Old standalone proposal callers have no provider evidence. Keep their legacy
  // format rather than guessing a provider. Studio always supplies the policy.
  if (proposal == null) policy ??= 'NATIVE';
  if (policy != null && (!['NATIVE','HYBRID','ADVANCED'].includes(policy)
      || (proposal != null) !== (planner != null)
      || planner != null && !['ollama','openai-compatible'].includes(planner)))
    throw Error('Invalid specification provenance.');
  const patch = patchSchema.parse(proposal ?? localPatch(prompt, prev));
  const selected = new Set([...(prev?.modules ?? []), ...patch.add]);
  if (selected.has('budget')) selected.add('ledger');
  if (selected.has('reservations')) selected.add('loans');
  if (selected.has('cart')) selected.add('orders');
  if (selected.has('orders')) selected.add('cart');
  if (['cart','wishlist','loans'].some(id => selected.has(id))) selected.add('catalog');
  const collections = [...(prev?.collections ?? [])];
  for (const c of patch.collections) {
    const existing = collections.find(v => v.name.toLowerCase() === c.name.toLowerCase());
    if (!existing) collections.push(c);
    else if (!isDeepStrictEqual(c.fields,existing.fields)
        || c.states && !isDeepStrictEqual(c.states,existing.states))
      throw Error('Changing saved fields requires a data migration. Add a separate collection.');
  }
  const limitations = [...(prev?.limitations ?? ['Browser demonstration only. Use fictional data. No server, payments, authentication or email delivery.'])];
  const inferred = !selected.size && !collections.length;
  if (inferred) {
    const entity = prompt.replace(/^(?:create|build|make|design) (?:me )?(?:an? )?/i,'').split(/ with | for | to |[.,]/i)[0]
      .replace(/ (app|tracker|management system|application|platform|website)$/i,'').trim();
    collections.push({name:label.safeParse(entity).success ? title(entity) : 'Records',fields:['Name','Details','Status']});
    limitations.push('Inferred a record editor. Describe entities as “track Samples with name, date and notes” for custom fields.');
  }
  const category = prev?.category ?? categories.find(([rx]) => rx.test(prompt.toLowerCase()))?.[1] ?? 'Workspace';
  const theme = patch.theme !== 'keep' ? patch.theme : prev?.theme ?? (selected.has('ledger') || selected.has('loans') ? 'green' : selected.has('profile') ? 'plum' : selected.has('cart') || selected.has('menu') ? 'clay' : 'blue');
  const navigation = patch.navigation !== 'keep' ? patch.navigation : prev?.navigation ?? (selected.has('board') || selected.has('ledger') ? 'sidebar' : 'top');
  const enabled = modules.filter(id => selected.has(id));
  const routes = [...enabled.filter(id => !['budget','reservations'].includes(id)), ...collections.map((_,i) => 'records-'+i)];
  const gaps = policy ? unsupported(prompt,inferred) : [];
  if (prev && theme === prev.theme && navigation === prev.navigation && enabled.join() === prev.modules.join() && collections.length === prev.collections.length) {
    if (gaps.length) throw Error('No supported change detected. '+gaps.map(gapMessage).join(' '));
    throw Error('No supported change detected. Try a color, mobile menu, wishlist, budget or “add Projects with title, date and notes”.');
  }
  const roles = unique([...(prev?.roles ?? []), ...(prompt.toLowerCase().match(/\b(student|librarian|doctor|admin|customer|manager|participant)s?\b/g) ?? [])]);
  const spec = {name:prev?.name ?? name, key, category, modules:enabled, collections, theme, navigation, routes,
    roles:roles.length ? roles : ['Visitor'], purpose:prev?.purpose ?? prompt, storage:'localStorage/v1',dependencies:['react','react-dom'],
    criteria:[...routes.map(id => 'Open '+id), ...enabled.map(id=>'Exercise '+id), 'Retain compatible browser data'],
    limitations:unique([...limitations,...gaps.map(gapMessage)])};
  if (policy) spec.sage = foundation(spec,policy,planner ?? 'deterministic',unique([...(prev?.sage?.unsupported ?? []),...gaps]));
  return specSchema.parse(spec);
}
