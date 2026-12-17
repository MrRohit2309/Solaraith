import {configuration} from './registry.mjs';

const field=(name,type,required=true,limits={},extra={})=>({name,required,constraints:{type,...limits},...extra});
const text=(name,required=true,type='text',maxLength=120)=>field(name,type,required,{minLength:1,maxLength});
const choice=(name,values,initial=values[0])=>field(name,'choice',true,{values},{default:initial});
const status=values=>choice('Status',values);
const phone=()=>text('Phone',false,'phone',24);
const email=()=>text('Email',false,'email',180);
const money=(name,min)=>field(name,'decimal',true,{min,max:1000000});
const notes=()=>text('Notes',false,'multiline',500);
const date=name=>field(name,'date');
const flag=name=>field(name,'boolean',true,{},{default:false});

// Presets are data only. After drafting, the application carries its complete
// configuration and does not depend on the preset or its future defaults.
const presets={
  tasks:{name:'Tasks',fields:[text('Title'),text('Description',false,'multiline',500),
    choice('Priority',['Low','Medium','High'],'Medium'),status(['To do','In progress','Done']),
    date('Due Date'),text('Owner',false)],search:[0,1,5],filter:[3,2],sort:[0,4],status:3},
  inventory:{name:'Products',fields:[field('Product name','text',true,{minLength:1,maxLength:120,requireLetter:true}),
    field('Quantity','integer',true,{min:0,max:1000000}),
    money('Price',0),flag('Active')],search:[0],filter:[3],sort:[0,1,2],sum:1},
  library:{name:'Books',fields:[text('Title'),text('Author'),text('ISBN',false),
    status(['Available','On loan','Reserved'])],search:[0,1,2],filter:[3],sort:[0,1],status:3},
  students:{name:'Students',fields:[text('Student name'),text('Course'),email(),
    status(['Enrolled','Graduated','Withdrawn'])],search:[0,1,2],filter:[3],sort:[0,1],status:3},
  expenses:{name:'Expenses',fields:[text('Description'),money('Amount',0.01),date('Date'),
    choice('Category',['Food','Travel','Housing','Other'])],search:[0],filter:[3],sort:[0,1,2],sum:1},
  contacts:{name:'Contacts',fields:[text('Name'),email(),phone(),notes(),flag('Favorite')],
    search:[0,1,2],filter:[4],sort:[0]},
  employees:{name:'Employees',fields:[text('Employee name'),text('Department'),email(),phone(),
    status(['Active','On leave','Inactive'])],search:[0,1,2],filter:[4],sort:[0,1],status:4}
};
export const presetNames=Object.keys(presets);
export function preset(name) {
  if (!Object.hasOwn(presets,name)) throw Error('Unknown collection preset.');
  const p=structuredClone(presets[name]);
  const ref=i=>'records-0-f'+i;
  const entries={records:{name:p.name},validation:{},forms:{fields:p.fields.map((f,i)=>({id:ref(i),...f}))},
    read:{},create:{},update:{},delete:{},storage:{strategy:'localStorage/v1'},navigation:{theme:'blue',navigation:'top'},
    search:{fields:p.search.map(ref)},filter:{fields:p.filter.map(ref)},sort:{fields:p.sort.map(ref)},
    dashboard:{count:true}};
  if (p.status!==undefined) {
    entries.status={field:ref(p.status)};
    entries.dashboard.groupBy=ref(p.status);
  }
  if (p.sum!==undefined) entries.dashboard.sum=ref(p.sum);
  return configuration(entries);
}
