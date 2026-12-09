// Test only. Run with an isolated backend configured for mock-readflow on port 19145.
// This fixed response must never be imported into a production generator.
import {createServer} from 'node:http';
import assert from 'node:assert/strict';

export const calls=[];
export const sample=String.raw`import {useEffect,useState} from 'react';
type Book={title:string,author:string,status:string};
const samples=[['Dune','Frank Herbert'],['Emma','Jane Austen'],['The Odyssey','Homer'],['Beloved','Toni Morrison'],['Gilead','Marilynne Robinson'],['Orlando','Virginia Woolf']];
const states=['Planned','Reading','Finished'];
export default function App(){
 const [books,set]=useState<Book[]>(()=>JSON.parse(localStorage.getItem('mock-reading')||'null')??samples.map(([title,author],i)=>({title,author,status:states[i%3]})));
 const [q,search]=useState(''),[status,filter]=useState(''),[open,toggle]=useState(false);
 useEffect(()=>{localStorage.setItem('mock-reading',JSON.stringify(books))},[books]);
 return <main className="container" style={{background:'#fffaf0',color:'#142743',padding:'4%',minHeight:'100vh'}}>
 <strong>MOCK INFERENCE · BROWSER TEST</strong><h1>ReadFlow</h1>
 <p>Books {books.length} · Finished {books.filter(b=>b.status==='Finished').length}</p>
 <button style={{background:'#87601c'}} data-testid="primary-action" onClick={()=>toggle(!open)}>{open?'Close':'Add book'}</button>
 {open&&<form onSubmit={e=>{e.preventDefault();const data=new FormData(e.currentTarget);set([...books,{title:String(data.get('title')),author:String(data.get('author')),status:'Planned'}]);toggle(false)}}>
 <input name="title" required aria-label="Title"/><input required name="author" aria-label="Author"/><button>Save</button></form>}
 <input type="search" aria-label="Search" placeholder="Search title or author" value={q} onChange={e=>search(e.target.value)}/>
 <select aria-label="Filter" value={status} onChange={e=>filter(e.target.value)}><option value="">All books</option>{states.map(s=><option key={s}>{s}</option>)}</select>
 <div style={{display:'grid',gridTemplateColumns:'repeat(auto-fit,minmax(min(100%,235px),1fr))',gap:14}}>
 {books.map((b,i)=>(!status||b.status===status)&&(b.title+' '+b.author).toLowerCase().includes(q.toLowerCase())&&
 <article key={i} className="card"><h2>{b.title}</h2><p>{b.author}</p>
 <select aria-label={'Status '+b.title} value={b.status} onChange={e=>set(books.map((old,j)=>i===j?{...old,status:e.target.value}:old))}>{states.map(s=><option key={s}>{s}</option>)}</select>
 <button onClick={()=>set(books.filter((_,j)=>j!==i))}>Remove</button></article>)}</div></main>
}
`;
export const mock=createServer(async(req,res)=>{
  try {
    assert.equal(req.url,'/api/chat');
    let raw='';
    for await(const chunk of req) raw+=chunk;
    const body=JSON.parse(raw);
    assert.equal(body.model,'mock-readflow');
    const prompt=body.messages.at(-1).content;
    const fields=body.format.required;
    const output=Object.fromEntries(fields.map(f=>[f,'fixture '+f]));
    if(fields.includes('purpose')){
      calls.push('requirements');
      Object.assign(output,{purpose:'Personal library',acceptance:'Search by author and change reading status',features:'Six books, add and remove, totals'});
    } else if(fields.includes('routes')){
      assert.ok(prompt.includes('Search by author and change reading status'));
      calls.push('architecture');
      Object.assign(output,{components:'LibraryGrid and status controls',clickInteraction:'Open add form'});
    } else if(fields.includes('source')){
      assert.ok(prompt.includes('Search by author and change reading status')&&prompt.includes('LibraryGrid and status controls'));
      calls.push('source');
      if(prompt.includes('Change the page heading')) assert.ok(prompt.includes('mock-reading'));
      output.source=prompt.includes('Fail import check')?'import x from "bad";':prompt.includes('Change the page heading')?
        sample.replace('<h1>ReadFlow','<h1>Updated library'):sample;
    } else {
      assert.ok(fields.includes('verdict')&&prompt.includes('mock-reading')&&prompt.includes('browser=PASSED'));
      calls.push('review');
      output.verdict=prompt.includes('Reject this candidate')?'REJECT':'APPROVE';
      output.findings='Mock reviewer inspected the submitted book controls.';
    }
    res.writeHead(200,{'Content-Type':'application/json'});
    res.end(JSON.stringify({model:body.model,created_at:new Date().toISOString(),done:true,done_reason:'stop',
      message:{role:'assistant',content:JSON.stringify(output)}}));
  } catch {res.writeHead(400);res.end();}
});
