import {useState,useEffect} from 'react';
import model from './model.json';
import {invalid,initialValue,type Field} from './fields';
import {edit,type Data,type Entry} from './logic';
import {load,save} from './storage';

type Entity={id:string;name:string;fields:Field[];search:string[];filter:string[];sort:string[]};
const entity=model.sage.entities[0] as Entity;
const fields=entity.fields;
const settings=Object.fromEntries(model.sage.capabilities.map(c=>[c.id,c.config])) as
  Record<string,{field?:string;groupBy?:string;sum?:string}>;
const index=(id:string)=>fields.findIndex(f=>f.id===id);
const field=(id:string)=>fields[index(id)];
const value=(row:Entry,id:string)=>row.values[index(id)];
const choices=(f:Field)=>f.constraints.type==='boolean'?['true','false']:f.constraints.values;
const display=(f:Field,v:string)=>!v?'—':f.constraints.type==='boolean'?(v==='true'?'Yes':'No'):v;
const numeric=(f:Field)=>['integer','decimal'].includes(f.constraints.type);
const status=settings.status?.field;
const overview=settings.dashboard;
const labels:Record<string,string>={[entity.id]:entity.name,dashboard:'Overview'};

function Control({f,v,change}:{f:Field;v:string;change:(next:string)=>void}) {
  const c=f.constraints;
  const shared={'aria-label':f.name,required:f.required,value:v,
    onChange:(e:{currentTarget:{value:string}})=>change(e.currentTarget.value)};
  const values=choices(f);
  if(values)return <select {...shared}><option value="">Choose…</option>
    {values.map(item=><option key={item} value={item}>{display(f,item)}</option>)}</select>;
  if(c.type==='multiline')return <textarea {...shared} minLength={c.minLength} maxLength={c.maxLength}/>;
  if(numeric(f))return <input {...shared} type="number" min={c.min} max={c.max} step={c.type==='integer'?1:0.01}/>;
  return <input {...shared} type={c.type==='phone'?'tel':c.type} minLength={c.minLength} maxLength={c.maxLength}/>;
}

function Dashboard({rows}:{rows:Entry[]}) {
  const {sum,groupBy}=overview;
  return <div className="grid">
    <article><small>{entity.name}</small><h2>{rows.length}</h2></article>
    {sum&&<article><small>Total {field(sum).name}</small><h2>{
      field(sum).constraints.type==='decimal'
        ?(rows.reduce((n,r)=>n+Math.round(Number(value(r,sum))*100),0)/100).toFixed(2)
        :rows.reduce((n,r)=>n+Number(value(r,sum)),0)
    }</h2></article>}
    {groupBy&&choices(field(groupBy))?.map(s=><article key={s}><small>{s}</small>
      <h2>{rows.filter(r=>value(r,groupBy)===s).length}</h2></article>)}
  </div>;
}

function Records({data,rows,update}:{data:Data;rows:Entry[];update:(next:Data,message:string)=>boolean}) {
  const [active,setActive]=useState('');
  const [deleting,confirm]=useState('');
  const [values,setValues]=useState(()=>fields.map(initialValue));
  const [errors,setErrors]=useState<string[]>([]);
  const [query,search]=useState('');
  const [filters,filter]=useState<Record<string,string>>({});
  const [order,sort]=useState('');
  const [descending,reverse]=useState(false);
  function select(row?:Entry) {
    setActive(row?.id??'');setValues(row?.values??fields.map(initialValue));setErrors([]);confirm('');
  }
  const visible=rows.filter(row=>(!query||entity.search.some(id=>value(row,id).toLowerCase().includes(query.toLowerCase())))
    && entity.filter.every(id=>!filters[id] || value(row,id)===filters[id]));
  if(order)visible.sort((a,b)=>{
    const left=value(a,order),right=value(b,order);
    const comparison=numeric(field(order))?Number(left)-Number(right):left.localeCompare(right);
    return descending?-comparison:comparison;
  });
  return <>
    <form noValidate className="editor" onSubmit={event=>{
      event.preventDefault();
      const clean=values.map(v=>v.trim());
      const issues=fields.map((f,i)=>invalid(f,clean[i]));
      // A malformed number can expose an empty value even in an optional input.
      for(const input of event.currentTarget.querySelectorAll('input')) {
        if(input.validity.badInput) {
          const i=fields.findIndex(f=>f.name===input.getAttribute('aria-label'));
          issues[i]=fields[i].error??fields[i].name+' has an invalid format.';
        }
      }
      setErrors(issues);
      if(issues.some(Boolean))return;
      if(update(edit(data,entity.id,{id:active||crypto.randomUUID(),values:clean}),active?'Changes saved':'Added')){
        select();search('');filter({});
      }
    }}>
      {fields.map((f,i)=><label key={f.id}>{f.name}{f.required?' *':' (optional)'}
        <Control f={f} v={values[i]} change={v=>setValues(values.map((s,j)=>i===j?v:s))}/>
        {errors[i]&&<span role="alert">{errors[i]}</span>}
      </label>)}
      <button>{active?'Save changes':'Add record'}</button>
      {active&&<button type="button" className="quiet" onClick={()=>select()}>Cancel</button>}
    </form>
    <div className="bar">
      {entity.search.length>0&&<input type="search" aria-label="Search" placeholder="Search" value={query} onChange={e=>search(e.target.value)}/>}
      {entity.filter.map(id=><label key={id}>{field(id).name} filter
        <select aria-label={field(id).name+' filter'} value={filters[id]??''} onChange={e=>filter({...filters,[id]:e.target.value})}>
          <option value="">All</option>{choices(field(id))?.map(s=><option key={s} value={s}>{display(field(id),s)}</option>)}
        </select></label>)}
      {entity.sort.length>0&&<label>Sort by<select aria-label="Sort by" value={order} onChange={e=>sort(e.target.value)}>
        <option value="">Original order</option>{entity.sort.map(id=><option key={id} value={id}>{field(id).name}</option>)}
      </select></label>}
      {order&&<button className="quiet" onClick={()=>reverse(!descending)}>{descending?'Descending':'Ascending'}</button>}
    </div>
    {visible.map(row=><article key={row.id}>
      <h3>{display(fields[0],row.values[0])}</h3>
      {fields.slice(1).map((f,i)=><p key={f.id} style={{whiteSpace:'pre-wrap'}}>{f.name} · {display(f,row.values[i+1])}</p>)}
      <div className="bar">
        {status&&<select aria-label={'Move '+row.values[0]} value={value(row,status)} disabled={active===row.id}
          onChange={e=>update(edit(data,entity.id,{...row,values:row.values.map((s,i)=>i===index(status)?e.target.value:s)}),'Status updated')}>
          {choices(field(status))?.map(v=><option key={v}>{v}</option>)}
        </select>}
        <button className="quiet" onClick={()=>select(row)}>Edit</button>
        {deleting===row.id?<><button onClick={()=>{
          if(update(edit(data,entity.id,row,true),'Deleted')){if(active===row.id)select();confirm('');}
        }}>Confirm delete</button><button className="quiet" onClick={()=>confirm('')}>Cancel</button></>
        :<button className="quiet" onClick={()=>confirm(row.id)}>Delete</button>}
      </div>
    </article>)}
    {!visible.length&&<p>No matching records.</p>}
  </>;
}

function route() {
  const id=location.hash.slice(1);
  return model.routes.includes(id)?id:entity.id;
}
export default function App() {
  const [data,setData]=useState(load);
  const [page,go]=useState(route);
  const [menu,setMenu]=useState(false);
  const [message,notice]=useState('');
  useEffect(()=>{
    const change=()=>go(route());
    window.addEventListener('hashchange',change);
    return ()=>window.removeEventListener('hashchange',change);
  },[]);
  function update(next:Data,message:string) {
    try {save(next);setData(next);notice(message);return true;}
    catch {notice('Browser storage unavailable or full. Changes were not saved.');return false;}
  }
  const rows=data.lists[entity.id]??[];
  return <div className={'shell '+model.navigation}>
    <header><strong>{model.name}</strong><button className="menu" aria-expanded={menu} onClick={()=>setMenu(!menu)}>Menu</button>
      <nav className={menu?'open':''}>{model.routes.map(id=><button key={id} aria-current={page===id?'page':undefined}
        onClick={()=>{go(id);if(window.parent===window)location.hash=id;setMenu(false);notice('');}}>{labels[id]}</button>)}</nav>
    </header>
    <main><h1>{labels[page]}</h1><div role="status">{message}</div>
      {page==='dashboard'?<Dashboard rows={rows}/>:<Records data={data} rows={rows} update={update}/>}
      <footer>Browser storage · Use fictional data only.</footer>
    </main>
  </div>;
}
