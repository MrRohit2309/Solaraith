import {useEffect,useState} from "react";
import {readBuild,reviewDecision,type Build} from "../../services/studio";
import WebsitePreview from "./WebsitePreview";

interface Revision {
  id:string; stage:string; number:number; state:string; digest:string|null;
  current:boolean; feedback:string; diagnostic:string|null;
}
interface Workspace { stages:string[]; status:string; history:Revision[]; generator:string }
interface Impact { digest:string; revisions:Revision[]; artifacts:{type:string;digest:string}[] }
const name=(stage:string)=>stage.toLowerCase().replaceAll("_"," ");
const message=(error:unknown)=>error instanceof Error?error.message:"Review request failed.";

export default function StageReview({project,build,onChange}:{project:string;build:Build;onChange:()=>void}) {
  const path="/"+build.id+"/review";
  const [workspace,setWorkspace]=useState<Workspace>();
  const [selected,select]=useState("");
  const [output,setOutput]=useState<Record<string,unknown>>();
  const [feedback,setFeedback]=useState("");
  const [impact,setImpact]=useState<Impact>();
  const [error,setError]=useState("");
  const [busy,setBusy]=useState(false);
  const [tick,refresh]=useState(0);
  useEffect(()=>{
    const controller=new AbortController();
    let timer:number;
    readBuild<Workspace>(project,path,controller.signal).then(data=>{
      if(controller.signal.aborted)return;
      setWorkspace(data);
      timer=window.setTimeout(()=>refresh(t=>t+1),["QUEUED","RUNNING"].includes(data.status)?700:2800);
    }).catch(e=>{if(!controller.signal.aborted)setError(message(e))});
    return ()=>{controller.abort();window.clearTimeout(timer)};
  },[project,path,tick,build.status]);
  const active=workspace?.history.find(r=>r.current&&r.state!=="APPROVED");
  const row=workspace?.history.find(r=>r.id===selected)??active??workspace?.history.at(-1);
  const revisionPath=path+"/revisions/"+row?.id;
  useEffect(()=>{
    const controller=new AbortController();setOutput(undefined);setImpact(undefined);setFeedback("");
    if(row?.digest)readBuild<Record<string,unknown>>(project,revisionPath,controller.signal)
      .then(data=>{if(!controller.signal.aborted)setOutput(data)}).catch(e=>{if(!controller.signal.aborted)setError(message(e))});
    return ()=>controller.abort();
  },[project,revisionPath,row?.digest]);
  async function act(action:string) {
    if(!row)return;
    setBusy(true);setError("");
    try {
      if(action==="impact")setImpact(await readBuild<Impact>(project,revisionPath+"/impact"));
      else {
        await reviewDecision(project,path+"/"+action,{requestId:crypto.randomUUID(),revisionId:row.id,
          number:row.number,digest:row.digest,feedback,impact:impact?.digest});
        select("");setImpact(undefined);setFeedback("");onChange();
      }
    }catch(e){setError(message(e))}
    finally {setBusy(false);refresh(t=>t+1)}
  }
  const current=row&&row.id===active?.id;
  const cancelled=workspace?.status==="CANCELLED";
  return <section aria-label="Stage review" className="stage-review">
    <h2>Stage review</h2>
    <p role="status">{workspace?.status==="AWAITING_REVIEW"?"Waiting for your approval":workspace?.status.replaceAll("_"," ")} · {build.generator}</p>
    <ol className="review-stages">{workspace?.stages.map(stage=>{
      const head=workspace.history.find(r=>r.current&&r.stage===stage);
      return <li key={stage}><button disabled={!head} aria-pressed={row?.stage===stage} onClick={()=>select(head?.id??"")}>
        {name(stage)} · {head?.state??"WAITING"}{head&&" · r"+head.number}</button></li>
    })}</ol>
    {row&&<>
      <h3>{name(row.stage)} · revision {row.number}</h3>
      <p>{row.state}{row.feedback&&" · Requested change: "+row.feedback}</p>
      {row.diagnostic&&<p role="alert">{row.diagnostic}</p>}
      {output&&Object.entries(output).filter(([key])=>key!=="preview").map(([key,value])=>
        <details key={key} open={key!=="source"&&key!=="usage"}><summary>{name(key)}</summary>
          <pre>{typeof value==="string"?value:JSON.stringify(value,null,2)}</pre></details>)}
      {output?.preview!=null&&<WebsitePreview key={revisionPath} studio projectId={project} workflowId={build.id} candidatePath={revisionPath+"/preview"}/>}
      <label>Stage feedback<textarea aria-label="Stage feedback" maxLength={6000} value={feedback}
        onChange={e=>setFeedback(e.target.value)}/></label>
      <div className="tools">
        {current&&!cancelled&&row.state==="REVIEW"&&<button className="primary" disabled={busy} onClick={()=>act("approve")}>
          {["BACKEND","DATABASE"].includes(row.stage)?"Acknowledge deferral & continue":row.stage==="DEVOPS"?"Approve final delivery":"Approve & Continue"}</button>}
        {current&&!cancelled&&["REVIEW","FAILED"].includes(row.state)&&<button disabled={busy||!feedback.trim()} onClick={()=>act("changes")}>Request Changes</button>}
        {current&&!cancelled&&row.state==="FAILED"&&<button disabled={busy} onClick={()=>act("retry")}>Retry stage</button>}
        {current&&workspace?.status==="AWAITING_REMOTE"&&<button disabled={busy} onClick={()=>act("authorize")}>Authorize remote AI for this workflow</button>}
        {current&&<button disabled={busy} onClick={()=>act(cancelled?"resume":"cancel")}>{cancelled?"Resume workflow":"Cancel workflow"}</button>}
        {row.current&&row.state==="APPROVED"&&!cancelled&&<button disabled={busy} onClick={()=>act("impact")}>Review reopen impact</button>}
      </div>
      {impact&&<div role="group" aria-label="Reopen confirmation"><p>Reopening {name(row.stage)} supersedes its approval.
        Affected downstream revisions: {impact.revisions.map(r=>name(r.stage)+" r"+r.number+" ("+r.state+")").join(", ")||"none"}.</p>
        <details><summary>Affected artifacts ({impact.artifacts.length})</summary>{impact.artifacts.map(a=><p key={a.type}>{a.type} · <code>{a.digest.slice(0,12)}</code></p>)}</details>
        <button disabled={busy||!feedback.trim()} onClick={()=>act("reopen")}>Confirm reopening</button>
        <button onClick={()=>setImpact(undefined)}>Keep approval</button></div>}
    </>}
    <details><summary>Revision and feedback history</summary>{workspace?.history.map(r=>
      <p key={r.id}><button onClick={()=>select(r.id)}>{name(r.stage)} r{r.number} · {r.current?r.state:"Superseded · "+r.state}</button> {r.feedback}</p>)}</details>
    {error&&<p role="alert">{error} <button onClick={()=>{setError("");refresh(t=>t+1)}}>Refresh review</button></p>}
  </section>;
}
