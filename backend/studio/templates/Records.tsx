import { useState } from 'react';
import { balance, edit, type Entry, type Data } from './logic';
import model from './model.json';

const today = new Date().toLocaleDateString('sv-SE');
const stages=['To do','In progress','Done'];
const numeric=/^(Amount|Quantity|Cost|Price|Stock|Count|Hours|Distance|Weight|Score|Units)$/i;
const inputType=(name:string)=>/date|deadline/i.test(name)?'date':numeric.test(name)?'number':/^email$/i.test(name)?'email':'text';
export const money=(n:number)=>n.toLocaleString('en-US',{style:'currency',currency:'USD'});
export type Props={data:Data; update:(d:Data,message:string)=>void; page:string};
export function Records({data,update,page,fields,states}:Props & {fields:string[];states?:string[]}) {
  const rows=data.lists[page]||[];
  const [active,setActive]=useState<Entry>();
  const [query,search]=useState('');
  const [filter,select]=useState('');
  const [status,setStatus]=useState('');
  const [sorted,sort]=useState(false);
  const [month,setMonth]=useState(today.slice(0,7));
  const [deleting,confirm]=useState('');
  const board=page==='board', ledger=page==='ledger';
  const choices:Record<string,string[]>={};
  if(board){choices.Priority=['Medium','High','Low'];choices.Status=stages}
  if(ledger)choices.Type=['Expense','Income'];
  if(states)choices.Status=states;
  const stateIndex=fields.indexOf('Status');
  const visible=rows.filter(r=>r.values.join(' ').toLowerCase().includes(query.toLowerCase()) &&
    (!filter || r.values[1]===filter) && (!status || r.values[stateIndex]===status) && (!ledger || r.values[4]?.startsWith(month)));
  if(sorted) visible.sort((a,b)=>a.values[0].localeCompare(b.values[0]));
  const summary=ledger ? balance(rows,month,data.budget) : null;
  function move(row:Entry,value:string) {
    const values=[...row.values]; values[stateIndex]=value;
    update(edit(data,page,{...row,values}),'Moved to '+value);
  }
  function card(row:Entry) {
    return <article key={row.id} draggable={board} onDragStart={e=>e.dataTransfer.setData('text/plain',row.id)}>
      <h3>{row.values[0]}</h3>
      <p>{row.values.slice(1).map((v,i)=>ledger&&i===1?money(+v):v).join(' · ')}</p>
      <div className="bar">
        {(board||states)&&<select aria-label={'Move '+row.values[0]} value={row.values[stateIndex]} onChange={e=>move(row,e.target.value)}>{(states??stages).map(v=><option key={v}>{v}</option>)}</select>}
        <button className="quiet" onClick={()=>setActive(row)}>Edit</button>
        {deleting===row.id ? <><button onClick={()=>{update(edit(data,page,row,true),'Deleted');setActive(undefined);confirm('')}}>Confirm delete</button><button className="quiet" onClick={()=>confirm('')}>Cancel</button></> :
          <button className="quiet" onClick={()=>confirm(row.id)}>Delete</button>}
      </div>
    </article>;
  }
  return <>
    {summary&&<>
      <div className="bar"><label>Month<input type="month" value={month} onChange={e=>setMonth(e.target.value||today.slice(0,7))}/></label>
      {(model.modules as string[]).includes('budget')&&<form className="bar" onSubmit={e=>{e.preventDefault();update({...data,budget:Number(new FormData(e.currentTarget).get('limit'))},'Budget updated')}}>
        <label>Monthly budget<input name="limit" type="number" min="0" max="1000000000" step=".01" required defaultValue={data.budget}/></label><button>Set budget</button></form>}</div>
      <div className="grid">{Object.entries({Balance:summary.net,Income:summary.income,Expenses:summary.expenses}).map(([k,v])=><article key={k}><small>{k}</small><h2>{money(v)}</h2>
        <meter aria-label={k} min="0" max={Math.max(summary.income,summary.expenses,data.budget,1)} value={Math.max(v,0)}/>
        <button className="quiet" onClick={()=>select(k==='Balance'?'':k.slice(0,k==='Expenses'?-1:undefined))}>Show {k==='Balance'?'all':k.toLowerCase()}</button></article>)}</div>
      {data.budget>0&&<p role="alert">{summary.over?'Over budget by ':'Remaining budget '}{money(Math.abs(data.budget-summary.expenses))}</p>}
    </>}
    <form className="editor" key={active?.id||'new'} onSubmit={e=>{
      e.preventDefault(); const form=e.currentTarget;
      const values=fields.map((_,i)=>String(new FormData(form).get(String(i))).trim());
      if(values.some(v=>!v)) return;
      update(edit(data,page,{id:active?.id||crypto.randomUUID(),values}),active?'Changes saved':'Added');
      if(ledger)setMonth(values[4].slice(0,7));
      form.reset();setActive(undefined);select('');setStatus('');search('');
    }}>
      {fields.map((f,i)=><label key={i}>{f}{choices[f]?<select aria-label={f} name={String(i)} defaultValue={active?.values[i]}>{choices[f].map(c=><option key={c}>{c}</option>)}</select>:
        <input name={String(i)} required maxLength={120} pattern=".*\S.*" type={inputType(f)}
          min={f==='Amount'?0.01:0} max={numeric.test(f)?1000000000:undefined} step={numeric.test(f)&&!['Quantity','Stock','Count'].includes(f)?'.01':undefined}
          defaultValue={active?.values[i]??(/date|deadline/i.test(f)?today:'')}/>}</label>)}
      <button>{active?'Save changes':board?'Add task':ledger?'Add transaction':'Add record'}</button>
      {active&&<button type="button" className="quiet" onClick={()=>setActive(undefined)}>Cancel</button>}
    </form>
    <div className="bar">
      <input type="search" placeholder="Search" aria-label="Search" value={query} onChange={e=>search(e.target.value)}/>
      {(board||ledger)&&<select aria-label={board?'Priority filter':'Type filter'} value={filter} onChange={e=>select(e.target.value)}><option value="">All {board?'priorities':'types'}</option>{choices[board?'Priority':'Type'].map(v=><option key={v}>{v}</option>)}</select>}
      {(board||states)&&<select aria-label="Status filter" value={status} onChange={e=>setStatus(e.target.value)}><option value="">All statuses</option>{(states??stages).map(v=><option key={v}>{v}</option>)}</select>}
      <button className="quiet" aria-pressed={sorted} onClick={()=>sort(!sorted)}>{sorted?'Original order':'Sort A–Z'}</button>
    </div>
    {!board&&!ledger&&fields.map((f,i)=>numeric.test(f)&&<p key={i}>Total {f.toLowerCase()} · {visible.reduce((sum,row)=>sum+Number(row.values[i]||0),0).toLocaleString('en-US')}</p>)}
    {board?<div className="grid lanes">{stages.map(stage=><section key={stage} onDragOver={e=>e.preventDefault()} onDrop={e=>{
      e.preventDefault();const row=rows.find(r=>r.id===e.dataTransfer.getData('text/plain'));if(row)move(row,stage)
    }}><h3>{stage} · {visible.filter(r=>r.values[3]===stage).length}</h3>{visible.filter(r=>r.values[3]===stage).map(card)}</section>)}</div>:visible.map(card)}
    {!visible.length&&<p>No matching records.</p>}
  </>;
}
