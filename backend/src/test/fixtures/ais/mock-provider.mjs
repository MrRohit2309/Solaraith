// Test-only Ollama-compatible responder. The fixtures are never used by a live workflow.
import {createServer} from 'node:http';
import assert from 'node:assert/strict';

const app=`
import {useState} from 'react';
type Task = {id:number; title:string; complete:boolean};
export default function App(){
  const [tasks,setTasks]=useState<Task[]>(()=>JSON.parse(localStorage.getItem('ais-test') ?? '[]'));
  const [title,setTitle]=useState('');
  const [editing,setEditing]=useState<number|null>(null);
  function save(next:Task[]) {
    setTasks(next);
    localStorage.setItem('ais-test',JSON.stringify(next));
    setTitle('');
    setEditing(null);
  }
  return <main className="app">
    <h1>Task manager</h1><label>Title <input data-testid="primary-input" value={title}
      onChange={event=>setTitle(event.target.value)}/></label>
    {editing===null
      ? <button data-testid="primary-action" onClick={()=>{if(title.trim())save([...tasks,{id:Date.now(),title:title.trim(),complete:false}]);}}>Add task</button>
      : <button onClick={()=>{if(title.trim())save(tasks.map(task=>task.id===editing?{...task,title:title.trim()}:task));}}>Save</button>}
    <ul>{tasks.map(task=><li key={task.id}><span>{task.title}</span>
      <button onClick={()=>{setEditing(task.id);setTitle(task.title);}}>Edit</button>
      <button onClick={()=>save(tasks.map(item=>item.id===task.id?{...item,complete:!item.complete}:item))}>Complete</button>
      <button onClick={()=>save(tasks.filter(item=>item.id!==task.id))}>Delete</button>
    </li>)}</ul><p>Completed: {tasks.filter(task=>task.complete).length}</p>
  </main>;
}
`;
createServer(async (request,response)=>{
  try {
    assert.equal(request.url,'/api/chat');
    let body='';
    for await(const chunk of request) body+=chunk;
    const input=JSON.parse(body);
    assert.equal(input.model,'ais-mock');
    assert.ok(input.format==null||input.format==='');
    const prompt=input.messages.at(-1).content;
    const answer=prompt.includes('exactly BROWSER')?'BROWSER\nUse React task state with localStorage.'
      :prompt.includes('src/App.tsx as conventional')?app
      :prompt.includes('Write complete styles.css')?'.app { max-width: 42rem; padding: 1rem; margin: auto; }'
      :'Task actions, validation and persistence require review.';
    response.writeHead(200,{'Content-Type':'application/json'});
    response.end(JSON.stringify({model:'ais-mock',done:true,done_reason:'stop',
      message:{role:'assistant',content:answer},prompt_eval_count:50,eval_count:20}));
  } catch(error) {console.error(error.message);response.writeHead(400).end();}
}).listen(19543,'127.0.0.1');
