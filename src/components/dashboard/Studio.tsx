import StageReview from "./StageReview";
import {useEffect,useState} from "react";
import {Link} from "react-router-dom";
import {startReview,resumeFrontend,authorizeBuild,cancelBuild,downloadBuild,readBuild,submitBuild,type Build,type Stage} from "../../services/studio";
import {getWorkflowTasks} from "../../services/workflowService";
import type {WorkflowTask} from "../../types/workflow";
import type {Project} from "../../types/project";
import WebsitePreview from "./WebsitePreview";
import "./studio.css";

const label=(v:Build)=>"v1."+((v.number??1)-1);
const message=(e:unknown)=>e instanceof Error?e.message:"Request failed";
function Source({project,version}:{project:string;version:Build}) {
  const [files,setFiles]=useState<Record<string,string>>({});
  const [path,choose]=useState("src/App.tsx");
  const [notice,setNotice]=useState("");
  const changed:string[]=JSON.parse(version.changed??"[]");
  useEffect(()=>{
    const controller=new AbortController();
    readBuild<Record<string,string>>(project,"/"+version.id+"/source",controller.signal).then(setFiles).catch(e=>{
      if(!controller.signal.aborted)setNotice(message(e));
    });
    return ()=>controller.abort();
  },[project,version.id]);
  const button=(p:string)=><button key={p} aria-pressed={path===p} onClick={()=>{choose(p);setNotice("")}}>{changed.includes(p)?"• ":""}{p.split("/").pop()}</button>;
  return <div className="source"><aside>{Object.keys(files).filter(p=>!p.includes("/")).map(button)}
    <details open><summary>src</summary>{Object.keys(files).filter(p=>p.startsWith("src/")).map(button)}</details></aside>
    <div className="min-w-0"><div className="tools"><code>{path}</code>
      <button disabled={!files[path]} onClick={()=>navigator.clipboard.writeText(files[path]).then(()=>setNotice("Copied")).catch(()=>setNotice("Select the code to copy it manually."))}>Copy file</button>{notice}</div>
      <pre>{files[path]?.split(/(\b(?:export|const|let|function|import|return|if|else|from|type|for|interface|true|false)\b|"[^"\n]*"|'[^'\n]*')/g).map((v,i)=>i%2?<span key={i} className={/^['"]/.test(v)?"literal":"keyword"}>{v}</span>:v)}</pre>
    </div></div>;
}

const roles=[
  ["REQUIREMENT","Requirements","Requirement","Define acceptance criteria"],
  ["ARCHITECTURE","Architecture","Architecture","Design components and data flow"],
  ["FRONTEND","Frontend","Frontend","Implement the application"],
  ["BACKEND","Backend","Backend","Assess server requirements"],
  ["DATABASE","Database","Database","Assess storage requirements"],
  ["TESTING","Testing","Testing","Verify the generated website"],
  ["CODE_REVIEW","Code review","Code Review","Review source against requirements"],
  ["DEVOPS","Delivery","DevOps","Verify and package the release"]
] as const;

function Team({project,build}:{project:string;build:Build}) {
  const [tasks,setTasks]=useState<WorkflowTask[]>([]);
  const [error,setError]=useState("");
  const events:Stage[]=JSON.parse(build.stages);
  useEffect(()=>{
    let stale=false;
    if(build.workflowRunId) getWorkflowTasks(project,build.workflowRunId).then(rows=>{
      if(!stale){setTasks(rows);setError("")}
    }).catch(e=>{if(!stale)setError(message(e))});
    return ()=>{stale=true};
  },[project,build]);
  const done=tasks.filter(t=>["COMPLETED","DEFERRED"].includes(t.status)).length;
  return <div className="team">
    <div className="tools"><h2>Engineering team</h2><strong>{build.generator}</strong>
      {tasks.length>0&&<span>{done} of {tasks.length} resolved</span>}</div>
    {error&&<p role="alert">{error}</p>}
    <div className="agent-grid">{roles.map(([id,event,name,job])=>{
      const task=tasks.find(t=>t.stage===id);
      const detail=events.filter(s=>s.name===event).at(-1);
      return <details key={id} data-state={task?.status}>
        <summary>{name} Agent <small>{task?.status??"…"}</small></summary>
        <p>{job}{detail?.end!==undefined&&" · "+(detail.end-detail.start)+" ms"}</p>
        {task?.outcomeReason&&<p>{task.outcomeReason}</p>}
        {detail?.log&&<p>{detail.log}</p>}
        {task?.failureReason&&<p>{task.failureReason}</p>}
      </details>;
    })}</div>
  </div>;
}

function Stages({build}:{build:Build}) {
  const stages:Stage[]=JSON.parse(build.stages);
  return <details open={!build.number}><summary>{build.status} · {build.generator} · {(build.generator.endsWith("Agent Development")||build.generator.startsWith("Interactive"))?build.attempts:build.attempts+"/"+build.allowance} AI attempts · {build.tokens} reported tokens</summary>
    {stages.map((s,i)=><p key={i}><strong>{s.name}</strong> · {s.status} {s.end!==undefined&&" · "+(s.end-s.start)+" ms"} {s.log&&" · "+s.log}</p>)}
    {build.summary&&<p>{build.summary}</p>}
    {build.number && !build.generator.endsWith("Agent Development") && !build.restoredFrom && !stages.some(s=>s.name==="Chrome runtime") && <p>Browser validation was disabled for this build.</p>}
  </details>;
}
export default function Studio({project,initialReview=""}:{project:Project;initialReview?:string}) {
  const [history,setHistory]=useState<Build[]>([]);
  const [selected,select]=useState("");
  const [prompt,setPrompt]=useState(project.description??"");
  const [ai,setAi]=useState(false);
  const [error,setError]=useState("");
  const [pending,setPending]=useState(false);
  const [remoteConsent,setRemoteConsent]=useState(false);
  const [loading,setLoading]=useState(true);
  const [source,showSource]=useState(false);
  const [width,size]=useState("100%");
  const [refresh,reload]=useState(0);
  const [tick,poll]=useState(0);
  const versions=history.filter(b=>b.number!==null);
  const head=versions[0];
  const view=versions.find(b=>b.id===selected)??head;
  const latest=history.find(b=>!b.finished)??history[0];
  const [choice,setChoice]=useState<"AGENTS"|"RULES">();
  const mode=head?(JSON.parse(head.specification??"{}").agentSource?"AGENTS":"RULES"):
    choice??(latest && !latest.generator.endsWith("Agent Development")?"RULES":"AGENTS");
  const reviewBuild=history.find(b=>b.generator.startsWith("Interactive · "));
  const [reviewId,selectReview]=useState(initialReview);
  const review=history.find(b=>b.id===reviewId)??reviewBuild;
  const nativeReview=reviewBuild?.generator==="Interactive · Native";
  const continuingReview=!!reviewBuild && (!head || JSON.parse(head.specification??"{}").agentSource);
  const busy=latest&&!latest.finished;
  const latestStages:Stage[]=latest?JSON.parse(latest.stages):[];
  const canRecoverFrontend=Boolean(latest?.finished && !latest.number
    && ["FAILED","BLOCKED"].includes(latest.status)
    && latest.generator.endsWith("Agent Development")
    && latestStages.some(s=>s.name==="Frontend"&&["FAILED","BLOCKED"].includes(s.status))
    && !latestStages.some(s=>["Backend","Database","Testing","Code review","Delivery"].includes(s.name)));
  useEffect(()=>setRemoteConsent(false),[latest?.workflowRunId,latest?.status]);
  useEffect(()=>{
    const controller=new AbortController();
    let timer:number;
    readBuild<Build[]>(project.id,"",controller.signal).then(rows=>{
      if(controller.signal.aborted)return;
      setHistory(rows);setLoading(false);
      if(rows.some(b=>b.number!==null))setPrompt(p=>p===project.description?"":p);
      if(rows.some(b=>!b.finished))timer=window.setTimeout(()=>poll(t=>t+1),850);
    }).catch(e=>{if(!controller.signal.aborted){setError(message(e));setLoading(false)}});
    return ()=>{controller.abort();window.clearTimeout(timer)};
  },[project.id,project.description,tick]);
  async function submit(restore?:string) {
    setPending(true);setError("");
    try {
      if(!restore&&continuingReview){await startReview(project.id,prompt.trim(),head?.id??null,reviewBuild?.generator.startsWith("Interactive · Adaptive AI Studio")?"AIS":undefined);selectReview("")}
      else await submitBuild(project.id,prompt.trim(),head?.id??null,restore??null,!restore&&mode==="RULES"&&ai,mode);
      setRemoteConsent(false);
      select("");showSource(false);setPrompt("");
    } catch(e){setError(message(e))}
    finally {poll(t=>t+1);setPending(false)}
  }
  async function authorizeAndStart(build:Build) {
    setPending(true);setError("");
    try {
      await authorizeBuild(project.id,build.id);
      setRemoteConsent(false);
    } catch(e){setError(message(e))}
    finally {poll(t=>t+1);setPending(false)}
  }
  function download(v:Build) {void downloadBuild(project.id,project.name,v).catch(e=>setError(message(e)))}
  const spec=view?.specification?JSON.parse(view.specification):null;
  return <main className="studio">
    <Link to="/dashboard">← Projects</Link>
    <div className="tools"><h1>{project.name}</h1>{head&&<b>{label(head)} active</b>}<span>{latest?.status??"Draft"}</span></div>
    <p>Created {new Date(project.createdAt).toLocaleString()} · Updated {new Date(latest?.finished??project.updatedAt).toLocaleString()}</p>
    {spec&&!spec.agentSource&&<p>Included · {[...spec.modules,...spec.collections.map((c:{name:string})=>c.name)].join(", ")}</p>}
    <details><summary>Requirements and scope</summary><p>{spec?.purpose??project.description}</p>
      {spec?.agentSource&&<><p>{spec.criteria.join(" · ")}</p><p>{spec.modules.join(" · ")}</p>
        <p>{spec.limitations.join(" ")}</p><p>{Object.values(spec.review).join(" · ")}</p></>}
      {spec&&!spec.agentSource&&<><p>Features · {[...spec.modules,...spec.collections.map((c:{name:string})=>c.name)].join(", ")}</p><p>{spec.limitations.join(" ")}</p></>}
      {!nativeReview&&!continuingReview&&mode==="RULES"&&<p>Check the feature list against your request. The local planner supports common workflows and editable collections. Custom integrations and unrecognized features require further development.</p>}
      <p>Remote AI workflows require explicit approval for their exact project and workflow IDs before execution.</p>
    </details>
    {review&&<StageReview key={review.id} project={project.id} build={review} onChange={()=>poll(t=>t+1)}/>}
    <section>
      {!nativeReview&&<><h2>{head?"Modify application":"Build application"}</h2>
      {view&&view.id!==head.id&&<p>Viewing {label(view)}. Changes apply to {label(head)}. Restore the selected version to continue from it.</p>}
      <textarea aria-label="Change request" value={prompt} maxLength={6000} disabled={!!busy||pending} onChange={e=>setPrompt(e.target.value)}
        placeholder="Change the theme to dark blue, or add a collection with custom fields…"/>
      <div className="tools">
        <button className="primary" disabled={loading||!!busy||pending||!prompt.trim()} onClick={()=>submit()}>{head?"Submit changes":"Build now"}</button>
        {!head&&!busy&&!continuingReview&&<select aria-label="Generation mode" value={mode} onChange={e=>setChoice(e.target.value as "AGENTS"|"RULES")}>
          <option value="AGENTS">AI Agent Development</option><option value="RULES">Rule-Based Studio</option></select>}
        {!continuingReview&&mode==="RULES"&&<label><input checked={ai} onChange={e=>setAi(e.target.checked)} type="checkbox"/> AI-assisted planning · deterministic source</label>}
        {busy&&!latest.generator.startsWith("Interactive")&&<button onClick={()=>cancelBuild(project.id,latest.id).then(()=>poll(t=>t+1)).catch(e=>setError(message(e)))}>Cancel build</button>}
        {latest?.finished&&!latest.number&&<button onClick={()=>{setPrompt(latest.prompt);setAi(latest.generator==="AI specification")}}>Reuse request</button>}
      </div>
      {canRecoverFrontend &&
        <button disabled={pending||!!busy} onClick={()=>{setPending(true);resumeFrontend(project.id,latest.id)
          .then(()=>poll(t=>t+1)).catch(e=>setError(message(e))).finally(()=>setPending(false))}}>
          Prepare Frontend recovery
        </button>}
      {latest?.status==="PREPARED"&&latest.workflowRunId&&<div role="group" aria-label="Remote AI authorization">
        <p>No agents have run yet. Exact approval scope: <code>{project.id}/{latest.workflowRunId}</code></p>
        <label><input type="checkbox" checked={remoteConsent} disabled={pending}
          onChange={e=>setRemoteConsent(e.target.checked)}/> I authorize remote AI for this workflow.</label>
        <button className="primary" disabled={!remoteConsent||pending} onClick={()=>authorizeAndStart(latest)}>
          Authorize remote AI and start
        </button>
      </div>}
      </>}
      {latest?.workflowRunId&&!latest.generator.startsWith("Interactive")&&<Team key={latest.id} project={project.id} build={latest}/>}
      {latest&&<Stages build={latest}/>}
      {error&&<p role="alert">{error} <button onClick={()=>{setError("");poll(t=>t+1)}}>Refresh</button></p>}
    </section>
    {view&&<section>
      <div className="tools"><h2>{label(view)} · {view.id===head.id?"Active":"Historical"}</h2>
        <select aria-label="Select version" value={view.id} onChange={e=>select(e.target.value)}>{versions.map(b=><option key={b.id} value={b.id}>{label(b)}</option>)}</select>
        <button onClick={()=>showSource(!source)}>{source?"Website preview":"View source code"}</button>
        <button className="primary" onClick={()=>download(view)}>Download ZIP</button>
        {view.id!==head.id&&<button disabled={!!busy||pending} onClick={()=>submit(view.id)}>Restore {label(view)}</button>}
      </div>
      <p>{view.prompt}</p>
      <p>{view.restoredFrom?"Restored · ":""}{spec?.agentSource?
        (spec.mock?"Mock inference":"AI-generated source")+" · "+spec.inferredFiles.join(", ")+" · deterministic scaffolding":
        nativeReview?"Native · deterministic source from approved specification":(view.generator==="AI specification"?"AI-assisted specification · deterministic source":"Rule-based source")}</p>
      <details><summary>{JSON.parse(view.changed??"[]").length} changed files</summary><p>{JSON.parse(view.changed??"[]").join(", ")||"No source changes"}</p></details>
      {source?<Source key={view.id} project={project.id} version={view}/>:<>
        <div className="tools">{[["Desktop","100%"],["Tablet","768px"],["Mobile","390px"]].map(([name,w])=><button key={name} aria-pressed={width===w} onClick={()=>size(w)}>{name}</button>)}
        <button onClick={()=>reload(refresh+1)}>Refresh preview</button>
        <button onClick={e=>void e.currentTarget.closest("section")?.requestFullscreen().catch(()=>setError("Fullscreen unavailable."))}>Full screen</button></div>
        <div style={{maxWidth:width,margin:"auto"}}><WebsitePreview studio key={view.id+":"+refresh} projectId={project.id} workflowId={view.id} storageScope={nativeReview?JSON.stringify(spec?.collections):undefined}/></div>
      </>}
    </section>}
    <h2>Version history and attempts</h2>
    {history.map(b=><section key={b.id}><div className="tools"><strong>{b.number?label(b):b.status}</strong><span>{new Date(b.created).toLocaleString()}</span>
      {b.generator.startsWith("Interactive")&&<button onClick={()=>selectReview(b.id)}>Inspect reviews</button>}
      {b.number&&<><button onClick={()=>{select(b.id);document.querySelector(".studio section:nth-of-type(2)")?.scrollIntoView()}}>Inspect</button><button onClick={()=>download(b)}>Download {label(b)}</button></>}</div>
      <p>{b.prompt}</p><Stages build={b}/></section>)}
  </main>;
}
