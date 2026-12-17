import {useEffect,useState} from "react";
import {readBuild,reviewDecision,type Build} from "../../services/studio";
import WebsitePreview from "./WebsitePreview";

interface Revision {
  id:string; stage:string; number:number; state:string; digest:string|null;
  current:boolean; feedback:string; diagnostic:string|null;
}
interface Workspace { stages:string[]; status:string; history:Revision[]; generator:string; progress?:{file?:string;attempt?:number} }
interface Impact { digest:string; revisions:Revision[]; artifacts:{type:string;digest:string}[] }
const name=(stage:string)=>stage.toLowerCase().replaceAll("_"," ");
const message=(error:unknown)=>error instanceof Error?error.message:"Review request failed.";

interface TypedField {
  id:string;name:string;required:boolean;default?:boolean|string|number;error?:string;
  constraints:{type:string;values?:string[];min?:number;max?:number;minLength?:number;maxLength?:number;requireLetter?:boolean};
}
interface NativeDraft {
  version?:number;registry?:{registryVersion:number};
  name:string; purpose:string; storage:string; navigation:string; theme:string;
  entity?:{name:string;fields:string[]|TypedField[];states?:string[]};
  functions?:{id:string;label:string}[]; operations?:string[]; pages?:string[];
  unsupported?:string[]; ambiguous?:string[]; criteria?:string[]; limitations?:string[];
  sage?:{registryVersion?:number;specificationVersion:number;generatorVersion:string;pages:{route:string}[];
    entities:{name:string;operations:string[];fields:TypedField[]}[]};
}
function RegistryHelp({draft,insert}:{draft:NativeDraft;insert?:(command:string)=>void}) {
  const fields=draft.sage?.entities[0]?.fields??draft.entity?.fields as TypedField[]|undefined;
  if(!fields?.length)return <p>Start a new draft with a complete request such as <code>Replace requirements: Preset: inventory</code>.</p>;
  const next="records-0-f"+fields.length;
  const definition=(required:boolean)=>{
    const base=required?"Reference":"SKU";
    let name=base;
    for(let n=2;fields.some(f=>f.name.toLowerCase()===name.toLowerCase());n++)name=base+" "+n;
    return "Field: "+JSON.stringify({id:next,name,required,constraints:{type:"text",minLength:1,maxLength:120}});
  };
  const example=(label:string,command:string)=><div>
    <button type="button" disabled={!insert} onClick={()=>insert?.(command)}>Insert {label}</button>
    <code style={{overflowWrap:"anywhere",userSelect:"all"}}> {command}</code>
  </div>;
  const filter=fields.find(f=>["choice","boolean"].includes(f.constraints.type));
  const choice=fields.find(f=>f.constraints.type==="choice");
  const textField=fields.find(f=>f.constraints.type==="text");
  return <details>
    <summary>Native deterministic revisions · one structured command per change</summary>
    <p>Copy a command or insert it into empty feedback. Edit it before requesting changes. Each example stands alone.</p>
    <p>Keep existing IDs and names. To edit a field, supply its full definition. New fields use distinct names and consecutive IDs from records-0-f0 through records-0-f7.</p>
    {fields.length<8?<>
      {example("required field",definition(true))}
      {example("optional field",definition(false))}
    </>:<p>All eight field slots are in use.</p>}
    {textField&&<>
      <p>For single-line text, add <code>"requireLetter":true</code> inside constraints to require a letter in any language.
        Omit it from the complete field definition to remove the rule. A field change starts separate browser storage.</p>
      {example(textField.constraints.requireLetter?"field without letter rule":"field with letter rule",
        "Field: "+JSON.stringify({...textField,constraints:{...textField.constraints,requireLetter:textField.constraints.requireLetter?undefined:true}}))}
    </>}
    <p>Use comma-separated field names to replace each list. Filters accept only choices and booleans. Change an example if it already matches your settings.</p>
    {example("search","Search by "+fields.slice(0,2).map(f=>f.name).join(", "))}
    {example("sort","Sort by "+fields[0].name)}
    {filter?example("filter","Filter by "+filter.name):<p>Filter by requires a choice or boolean field first.</p>}
    <p>Set a field’s choices with 2–12 distinct labels. This replaces its constraints and selects the first value if the current default is absent.</p>
    {choice?example("choices","Set "+choice.name+" choices: Standard, Special")
      :<p>Syntax for a choice field is <code>Set FIELD choices: Standard, Special</code>. This collection has no choice fields.</p>}
  </details>;
}
function NativeSummary({draft,gaps}:{draft:NativeDraft;gaps:string[]}) {
  const entity=draft.sage?.entities[0];
  const registry=draft.registry?.registryVersion??draft.sage?.registryVersion;
  const typed=registry?(entity?.fields??draft.entity?.fields) as TypedField[]|undefined:undefined;
  const fields=entity?.fields.map(f=>f.name+" ("+(f.constraints.values?.join(" / ")??f.constraints.type)+")")
    ?? draft.entity?.fields;
  return <div aria-label="Native specification">
    <h4>{draft.name} · Native · deterministic</h4>
    <p>{draft.purpose}</p>
    {gaps.length>0&&<div role="alert" style={{overflowWrap:"anywhere"}}><strong>Resolve before approval</strong>{gaps.map(gap=><p key={gap}>{gap}</p>)}</div>}
    {typed&&<>
      <h4>{entity?.name??draft.entity?.name} · Registry v{registry}</h4>
      <ul>{typed.map(f=>{
        const c=f.constraints;
        return <li key={f.id}><strong>{f.name}</strong> · <code>{f.id}</code> · {c.type} · {f.required?"required":"optional"}
          {c.values&&" · "+c.values.join(" / ")}
          {c.min!=null&&" · "+c.min+" to "+c.max}
          {c.minLength!=null&&" · "+c.minLength+"–"+c.maxLength+" characters"}
          {c.requireLetter&&" · must contain at least one letter"}
          {f.default!==undefined&&" · default "+String(f.default)}
          {f.error&&" · "+f.error}</li>;
      })}</ul>
    </>}
    {!typed&&fields&&<p>{entity?.name??draft.entity?.name} · all fields required · {fields.join(", ")}</p>}
    <ul>{draft.functions?.map(f=><li key={f.id}>{f.label}</li>)??draft.criteria?.map(c=><li key={c}>{c}</li>)}</ul>
    <p>{(entity?.operations??draft.operations)?.join(" · ")}</p>
    {draft.storage&&<p>{draft.sage?.pages.map(p=>p.route).join(" · ")??draft.pages?.map(p=>"#"+p).join(" · ")} · {draft.navigation} navigation · {draft.theme} theme · {draft.storage}</p>}
    {draft.sage&&<p>SAGE v{draft.sage.specificationVersion} · {draft.sage.generatorVersion} · {draft.limitations?.join(" ")}</p>}
  </div>;
}

export default function StageReview({project,build,onChange}:{project:string;build:Build;onChange:()=>void}) {
  const path="/"+build.id+"/review";
  const [workspace,setWorkspace]=useState<Workspace>();
  const [selected,select]=useState("");
  const [output,setOutput]=useState<Record<string,unknown>>();
  const [feedback,setFeedback]=useState("");
  const [recoveryApp,setRecoveryApp]=useState<File>();
  const [recoveryStyles,setRecoveryStyles]=useState<File>();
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
    setRecoveryApp(undefined);setRecoveryStyles(undefined);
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
        const recovery=action==="recover"?{app:await recoveryApp?.text(),styles:await recoveryStyles?.text()}:{};
        await reviewDecision(project,path+"/"+action,{requestId:crypto.randomUUID(),revisionId:row.id,
          number:row.number,digest:row.digest,feedback,impact:impact?.digest,...recovery});
        select("");setImpact(undefined);setFeedback("");onChange();
      }
    }catch(e){setError(message(e))}
    finally {setBusy(false);refresh(t=>t+1)}
  }
  const current=row&&row.id===active?.id;
  const native=workspace?.generator==="Interactive · Native";
  const editable=!native||row?.stage==="REQUIREMENT"||row?.stage==="ARCHITECTURE";
  const draft=native?(output?.requirements??output?.specification) as NativeDraft|undefined:undefined;
  const gaps=[...(draft?.unsupported??[]),...(draft?.ambiguous??[])];
  const binding=output?.binding as {revision:string}|undefined;
  const cancelled=workspace?.status==="CANCELLED";
  const canRecover=current&&workspace?.status==="STAGE_FAILED"&&
    workspace.generator.startsWith("Interactive · Adaptive AI Studio")&&row?.stage==="FRONTEND"&&row.state==="FAILED";
  return <section aria-label="Stage review" className="stage-review">
    <h2>Stage review</h2>
    <p role="status">{workspace?.status==="AWAITING_REVIEW"?"Waiting for your approval":workspace?.status.replaceAll("_"," ")} · {build.generator}</p>
    {workspace?.status==="RUNNING"&&workspace.progress?.file&&<p>Generating and validating {workspace.progress.file} · attempt {workspace.progress.attempt}</p>}
    <ol className="review-stages">{workspace?.stages.map(stage=>{
      const head=workspace.history.find(r=>r.current&&r.stage===stage);
      return <li key={stage}><button disabled={!head} aria-pressed={row?.stage===stage} onClick={()=>select(head?.id??"")}>
        {name(stage)} · {head?.state??"WAITING"}{head&&" · r"+head.number}</button></li>
    })}</ol>
    {row&&<>
      <h3>{name(row.stage)} · revision {row.number}</h3>
      <p>{row.state}{row.feedback&&" · Requested change: "+row.feedback}</p>
      {row.diagnostic&&<p role="alert">{row.diagnostic}</p>}
      {draft&&<NativeSummary draft={draft} gaps={gaps}/>}
      {output&&Object.entries(output).filter(([key])=>key!=="preview").map(([key,value])=>
        <details key={key} open={(!native||!["binding","requirements","specification"].includes(key))&&key!=="source"&&key!=="usage"}><summary>{name(key)}</summary>
          <pre>{typeof value==="string"?value:JSON.stringify(value,null,2)}</pre></details>)}
      {output?.preview!=null&&<WebsitePreview key={revisionPath} studio projectId={project} workflowId={build.id} storageScope={native?row.id:undefined} candidatePath={revisionPath+"/preview"}/>}
      {native&&(editable?<>{draft&&(draft.version===2||draft.sage?.registryVersion
        ?<RegistryHelp draft={draft} insert={feedback||busy?undefined:setFeedback}/>
        :<p>Try “Add a Due Date field”, “Add a dashboard” or “Use green”.</p>)}
        {row.stage==="REQUIREMENT"&&<p>To clarify or remove a request, start with “Replace requirements:” and give the full revised scope.</p>}</>
        :<p>To change the application, reopen the approved requirements or architecture.</p>)}
      {editable&&<label>Stage feedback<textarea aria-label="Stage feedback" maxLength={6000} value={feedback}
        onChange={e=>setFeedback(e.target.value)}/></label>}
      <div className="tools">
        {current&&!cancelled&&row.state==="REVIEW"&&<button className="primary" disabled={busy||(native&&(binding?.revision!==row.id||gaps.length>0||!!feedback))} onClick={()=>act("approve")}>
          {(["BACKEND","DATABASE"].includes(row.stage)&&!output?.notes)?"Acknowledge deferral & continue":row.stage==="DEVOPS"?"Approve final delivery":"Approve & Continue"}</button>}
        {editable&&current&&!cancelled&&["REVIEW","FAILED"].includes(row.state)&&<button disabled={busy||!feedback.trim()} onClick={()=>act("changes")}>Request Changes</button>}
        {current&&!cancelled&&row.state==="FAILED"&&<button disabled={busy} onClick={()=>act("retry")}>Retry stage</button>}
        {current&&workspace?.status==="AWAITING_REMOTE"&&<button disabled={busy} onClick={()=>act("authorize")}>Authorize remote AI for this workflow</button>}
        {current&&<button disabled={busy} onClick={()=>act(cancelled?"resume":"cancel")}>{cancelled?"Resume workflow":"Cancel workflow"}</button>}
        {editable&&row.current&&row.state==="APPROVED"&&!cancelled&&<button disabled={busy} onClick={()=>act("impact")}>Review reopen impact</button>}
      </div>
      {canRecover&&<div key={row.id} role="group" aria-label="Recover Frontend source">
        <p>Upload App.tsx and optionally styles.css, or leave both empty to use the compiled checkpoint. Recovery validates a new revision without an AI call.</p>
        <label>App.tsx <input type="file" accept=".tsx" disabled={busy} onChange={e=>setRecoveryApp(e.target.files?.[0])}/></label>
        <label>styles.css <input type="file" accept=".css" disabled={busy} onChange={e=>setRecoveryStyles(e.target.files?.[0])}/></label>
        <button disabled={busy||[recoveryApp,recoveryStyles].some(file=>file!=null&&file.size>32000)} onClick={()=>act("recover")}>Recover Frontend</button>
      </div>}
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
