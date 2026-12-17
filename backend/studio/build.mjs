import {readFileSync, writeFileSync, mkdirSync, symlinkSync, readdirSync, existsSync} from 'node:fs';
import {join, dirname, resolve} from 'node:path';
import {fileURLToPath} from 'node:url';
import {createHash} from 'node:crypto';
import {spawnSync} from 'node:child_process';
import {plan} from './spec.mjs';
import {validateApproved} from './native-review.mjs';
import {registryGenerator,semanticGenerator} from './registry.mjs';

const root=fileURLToPath(new URL('../../',import.meta.url));
const templates=fileURLToPath(new URL('./templates/',import.meta.url));
const json=o=>JSON.stringify(o,null,2)+'\n';
const palette={blue:'#2854c5',green:'#006951',clay:'#9c4023',plum:'#773e91',navy:'#8ac9ff'};
function colors(theme) {
  const dark=theme==='navy';
  return ':root { --accent:'+palette[theme]+'; '+(dark?
    '--canvas:#08182e; --paper:#102741; --ink:#edf6ff; --muted:#b0c8e0; --on:#08182e; --line:#233e58; color-scheme:dark':
    '--canvas:#f6f7f8; --paper:#fff; --ink:#18242c; --muted:#515e66; --on:#fff; --line:#dce3e6')+' }\n';
}
function inventory(spec) {
  const library=spec.modules.includes('loans');
  const rows=library || spec.category==='Books'?[
    ['The Left Hand of Darkness','Fiction','Ursula K. Le Guin',16,'📘'],['A Brief History of Time','Science','Stephen Hawking',22,'📗'],
    ['The Odyssey','Classics','Homer',14,'📙'],['The Dispossessed','Fiction','Ursula K. Le Guin',18,'📕']]:
    spec.modules.includes('menu')?[
      ['Garden focaccia','Small plates','Rosemary and sea salt',9,'🥖'],['Lemon pasta','Mains','Parmesan and basil',19,'🍝'],['Pear tart','Desserts','Almond cream',11,'🥧']]:
    [['Canvas tote','Accessories','Heavy cotton, natural',32,'👜'],['Weekend jacket','Clothing','Olive, relaxed fit',89,'🧥'],
      ['Everyday tee','Clothing','Organic cotton, sky',24,'👕'],['Trail sneaker','Shoes','Breathable mesh',64,'👟'],
      ['Studio cap','Accessories','Washed twill',29,'🧢'],['Running shorts','Clothing','Lightweight cotton',39,'🩳']];
  return rows.map(([name,category,subtitle,price,art],i)=>({name,category,subtitle,price,art,stock:library?(i===3?0:1):5+i}));
}

const manifest={
  name:'generated-application',private:true,type:'module',
  scripts:{dev:'vite',typecheck:'tsc --noEmit',build:'tsc --noEmit && vite build --base ./',test:'node test.mjs'},
  dependencies:{},devDependencies:{}
};
const config={compilerOptions:{target:'ES2022',lib:['ES2022','DOM','DOM.Iterable'],strict:true,module:'ESNext',moduleResolution:'Bundler',
  jsx:'react-jsx',types:['vite/client'],resolveJsonModule:true,skipLibCheck:true,noEmit:true},include:['src']};
const assets=['logic.ts','storage.ts','Records.tsx','App.tsx','styles.css','test.mjs'];
function sources(spec,base) {
  const {name,key,category,modules,collections,routes,navigation}=spec;
  const model={name,key,category,modules,collections,routes,navigation};
  const registered=spec.sage?.specificationVersion===2;
  const semantic=registered && spec.sage.generatorVersion===semanticGenerator;
  if(registered){
    if(!semantic && spec.sage.generatorVersion!==registryGenerator)throw Error('Unsupported registry generator.');
    model.sage=spec.sage;
    const {name,fields}=spec.sage.entities[0];
    model.layout=createHash('sha256').update(JSON.stringify([name,fields])).digest('hex');
  }
  // Versioned source is immutable. Only replace the files owned by each changed setting.
  const files={...base};
  if (!base) {
    const sources=registered?{'src/App.tsx':'RegistryApp.tsx','src/storage.ts':'registry-storage.ts',
      'src/logic.ts':'logic.ts','src/styles.css':'styles.css','src/fields.ts':semantic?'fields-v3.ts':'fields.ts','test.mjs':'registry-test.mjs'}
      :Object.fromEntries(assets.map(file=>[file==='test.mjs'?file:'src/'+file,file]));
    for(const [path,file] of Object.entries(sources))files[path]=readFileSync(join(templates,file),'utf8');
    if(semantic)files['test.mjs']+=readFileSync(join(templates,'letter-test.mjs'),'utf8');
    files['index.html']='<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1"><title>Application</title></head><body style="margin:0"><div id="root"></div><script type="module" src="/src/main.tsx"></script></body></html>';
    files['src/main.tsx']='import {createRoot} from "react-dom/client";\nimport App from "./App";\nimport "./styles.css";\nimport "./theme.css";\ncreateRoot(document.getElementById("root")!).render(<App/>);\n';
    files['tsconfig.json']=json(config);
    files['package.json']=json(manifest);
    if(!registered)files['src/items.json']=json(inventory(spec));
  }
  files['src/theme.css']=colors(spec.theme);
  files['src/model.json']=json(model);
  files['README.md']=['# '+name,'A browser-local '+category+' demo built with React, TypeScript and Vite.',
    'Features: '+[...modules,...collections.map(c=>c.name+' ('+c.fields.join(', ')+')')].join(', '),
    'Use Node 24 or newer. Run npm install, npm test, npm run build and npm run dev from this directory.',
    registered?'Browser-local records are scoped to this project and field layout. Use fictional data only.':
    'Sample records are fictional. Changes persist in this browser using project-specific localStorage. Reset demo clears them.',
    'Replace src/storage.ts with an authenticated data service before using real data. '+spec.limitations.join(' ')].join('\n\n')+'\n';
  return files;
}
function run(script,...args) {
  const result=spawnSync(process.execPath,['--max-old-space-size=512',script,...args],{encoding:'utf8',timeout:35000,maxBuffer:256000});
  if(result.status!==0) {
    const code=(result.stdout+result.stderr).match(/(?:src\/[\w.]+\(\d+,\d+\): error TS\d+|AssertionError|SyntaxError|TypeError)/)?.[0];
    throw Error('Validation exited '+(result.status??'on timeout')+(code?' · '+code:'')+'.');
  }
  return result.stdout.trim();
}
let stage;
function start(name) { stage=name; console.log(JSON.stringify({stage})); }
function done(log) {console.log(JSON.stringify({stage,log}));}
async function build() {
  const input=JSON.parse(readFileSync('input.json','utf8'));
  start('Application specification');
  const direct=Object.hasOwn(input,'approvedSpecification');
  if (direct && Object.keys(input).some(k=>!['approvedSpecification','key','browser'].includes(k)))
    throw Error('Invalid approved compiler input.');
  const spec=direct?validateApproved(input.approvedSpecification,input.key):plan(input);
  done('Validated '+spec.routes.length+' routes · '+spec.theme+' theme');
  start('Dependencies');
  const modules=join(root,'node_modules');
  for(const dep of ['react','react-dom','typescript','vite','@types/react','@types/react-dom']) {
    const version=JSON.parse(readFileSync(join(modules,dep,'package.json'),'utf8')).version;
    manifest[dep.startsWith('react')?'dependencies':'devDependencies'][dep]=version;
  }
  symlinkSync(modules,'node_modules','dir');
  done('Resolved pinned React, Vite and TypeScript tools');
  start('Source validation');
  const files=input.restore?input.base:sources(spec,input.base);
  const expected=sources(spec,null);
  const changed=[];
  if(Object.keys(files).length!==Object.keys(expected).length) throw Error('Invalid source tree.');
  for(const [path,value] of Object.entries(files)) {
    if(!Object.hasOwn(expected,path)||typeof value!=='string'||!value.trim()||value!==expected[path])
      throw Error('Unexpected source or incompatible template revision. Source validation stopped.');
    if(input.current?.[path]!==value) changed.push(path);
    mkdirSync(dirname(path),{recursive:true});writeFileSync(path,value);
  }
  done('Checked '+Object.keys(files).length+' files against the trusted manifest · '+changed.length+' changed');
  start('TypeScript');
  run(join(modules,'typescript/bin/tsc'),'--noEmit','--pretty','false');
  done('tsc --noEmit · exit 0');
  start('Production build');
  run(join(modules,'vite/bin/vite.js'),'build','--base','./');
  if(!existsSync(resolve('dist/index.html'))) throw Error('Missing production entry point.');
  done('vite build --base ./ · exit 0 · dist/index.html');
  start('Regression tests');
  done('node test.mjs · exit 0 · '+run('test.mjs'));
  if(input.browser) {
    start('Chrome runtime');
    const {exercise}=await import('./browser.mjs');
    try {await exercise(spec)} catch {throw Error('Browser validation failed. Check Chrome, routes, forms and mobile layout.')}
    done('Passed Chrome navigation and mobile checks for '+spec.routes.length+' routes');
  }
  start('Bundle review');
  const names=readdirSync('dist/assets');
  if(names.length!==2 || !names.some(n=>n.endsWith('.css')) || !names.some(n=>n.endsWith('.js'))) throw Error('Unexpected bundle assets.');
  if(input.previous && !input.restore && input.previous.routes.some(p=>!spec.routes.includes(p))) throw Error('Existing route lost.');
  writeFileSync('result.json',json({files,spec,changed}));
  done('Checked production assets and retained routes');
}
try {await build()} catch(error) {
  const safe=/^(Browser validation|No supported|Changing saved|Validation exited|Unexpected source|Missing production|Existing route)/.test(error.message);
  console.log(JSON.stringify({error:safe?error.message:'Invalid specification, dependencies or source files. Check the requested fields and tooling.'}));
  process.exitCode=1;
}
