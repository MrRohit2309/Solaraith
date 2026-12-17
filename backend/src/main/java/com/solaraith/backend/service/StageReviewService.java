package com.solaraith.backend.service;

import static com.solaraith.backend.service.AgentArtifact.*;
import com.fasterxml.jackson.databind.*;
import com.solaraith.backend.entity.*;
import com.solaraith.backend.exception.*;
import com.solaraith.backend.repository.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.time.Instant;
import java.util.*;

@Service
public class StageReviewService {
    public record Start(String prompt, UUID parent, String policy) {}
    public record Decision(UUID requestId, UUID revisionId, int number, String digest, String feedback, String impact) {}
    public record Recover(UUID requestId,UUID revisionId,int number,String app,String styles) {}
    record RecoverySource(String app,String styles) {}
    public record Header(UUID id, TaskStage stage, int number, boolean current, String state, String digest,
                         String feedback, String diagnostic, JsonNode inputs, Instant created) {}
    public record AffectedArtifact(UUID revision, String type, String digest) {}
    public record Impact(List<Header> revisions,List<AffectedArtifact> artifacts,String digest) {}
    record Work(AgentArtifactStore.Scope scope, Header revision, WorkflowTask task, String prompt,
                JsonNode previous, Map<TaskStage,JsonNode> approved, boolean remote, GenerationPolicy policy, boolean adaptive, RecoverySource recovery) {
        Work(AgentArtifactStore.Scope scope, Header revision, WorkflowTask task, String prompt,
             JsonNode previous, Map<TaskStage,JsonNode> approved, boolean remote, GenerationPolicy policy) {
            this(scope,revision,task,prompt,previous,approved,remote,policy,false,null);
        }
    }
    static final String PREFIX="Interactive · ";
    static final String NATIVE=PREFIX+"Native";
    static final String AIS=PREFIX+"Adaptive AI Studio";
    static final String AIS_MOCK=AIS+" (mock)";

    private static boolean adaptive(String generator) {return AIS.equals(generator)||AIS_MOCK.equals(generator);}
    private final JdbcTemplate db;
    private final ObjectMapper json;
    private final ProjectRepository projects;
    private final ApplicationBuildRepository builds;
    private final WorkflowTaskRepository tasks;
    private final StudioWorkflowService workflows;
    private final AgentArtifactStore artifacts;
    private final RemoteGenerationLimits limits;
    private final ProductInput guard;
    private final GeneratedFileRepository candidateFiles;
    private final boolean enabled, mock;

    StageReviewService(JdbcTemplate db,ObjectMapper json,ProjectRepository projects,ApplicationBuildRepository builds,
                       WorkflowTaskRepository tasks,StudioWorkflowService workflows,AgentArtifactStore artifacts,
                       RemoteGenerationLimits limits,ProductInput guard,GeneratedFileRepository candidateFiles,
                       @Value("${app.studio.review.enabled:false}") boolean enabled,
                       @Value("${SOLARAITH_MOCK_INFERENCE:false}") boolean mock) {
        this.db=db; this.json=json; this.projects=projects; this.builds=builds; this.tasks=tasks;
        this.workflows=workflows; this.artifacts=artifacts; this.limits=limits; this.guard=guard;
        this.enabled=enabled; this.mock=mock; this.candidateFiles=candidateFiles;
    }
    private static ResourceNotFoundException missing() { return new ResourceNotFoundException("Review workspace unavailable."); }
    static void require(boolean ok,String message) { if(!ok) throw new DuplicateResourceException(message); }
    private JsonNode parse(String value) {
        try {return json.readTree(value);} catch(Exception ex){throw new IllegalStateException("Invalid stored review document.",ex);}
    }
    private ApplicationBuild owned(UUID project,UUID build,UUID owner,boolean lock) {
        if(!enabled) throw missing();
        if(lock) projects.lockOwned(project,owner).orElseThrow(StageReviewService::missing);
        else projects.findByIdAndUserId(project,owner).orElseThrow(StageReviewService::missing);
        return (lock?builds.lockForCancellation(project,build):builds.findByProjectIdAndId(project,build))
                .filter(b->b.generator!=null && b.generator.startsWith(PREFIX)).orElseThrow(StageReviewService::missing);
    }
    @Transactional
    public StudioService.Submission start(UUID project, UUID owner, Start request) {
        if(!enabled) throw new IllegalArgumentException("Interactive reviews require migration 003 and SOLARAITH_STAGE_REVIEWS=true.");
        var p=projects.lockOwned(project,owner).orElseThrow(StageReviewService::missing);
        require(p.isStudio(),"Select a versioned Studio project.");
        guard.safe(request.prompt());
        boolean nativeReview="NATIVE".equals(request.policy());
        boolean adaptive="AIS".equals(request.policy());
        if(request.policy()!=null && !nativeReview && !adaptive && !"ADVANCED".equals(request.policy()))
            throw new IllegalArgumentException("Unknown interactive generation policy.");
        if(nativeReview) guard.safe(p.getName());
        var history=builds.findAllByProjectIdOrderByCreatedDesc(project);
        require(history.stream().noneMatch(h->h.getFinished()==null),"Another build is active.");
        UUID head=history.stream().filter(h->h.getNumber()!=null).map(ApplicationBuildRepository.Info::getId).findFirst().orElse(null);
        require(Objects.equals(head,request.parent()),"The active release changed.");
        require(!nativeReview || history.isEmpty(),"Start Native interactive generation in a new Studio project.");
        require(history.stream().noneMatch(h->NATIVE.equals(h.getGenerator())),
                "Resume or reopen the Native workspace for this project.");
        if(head!=null) require(parse(builds.findById(head).orElseThrow().specification).path("agentSource").asBoolean(),
                "Continue a Rules release using its original generation mode.");
        var b=new ApplicationBuild();
        b.project=p; b.parentId=head; b.prompt=request.prompt();
        b.generator=nativeReview?NATIVE:adaptive?(mock?AIS_MOCK:AIS):PREFIX+(mock?"Mock inference":"AI agents");
        var run=workflows.create(p,b);
        builds.saveAndFlush(b);
        db.update("insert into studio_reviews(build_id) values (?)",b.id);
        enqueue(b,TaskStage.REQUIREMENT,"");
        p.setStatus(ProjectStatus.BUILDING);
        return new StudioService.Submission(b.id,run.getId(),b.status,"AWAITING_REMOTE".equals(b.status));
    }

    private static final String HEADERS="select id,stage,number,current,state,digest,feedback,diagnostic,inputs::text,created_at from studio_stage_revisions ";
    List<Header> history(UUID build) {
        return db.query(HEADERS+"where build_id=? order by created_at,number",(rs,n)->new Header(
                rs.getObject(1,UUID.class),TaskStage.valueOf(rs.getString(2)),rs.getInt(3),rs.getBoolean(4),
                rs.getString(5),rs.getString(6),rs.getString(7),rs.getString(8),parse(rs.getString(9)),rs.getTimestamp(10).toInstant()),build);
    }
    public record Summary(UUID build, String status, TaskStage stage, int number, String state) {}
    @Transactional(readOnly=true)
    public List<Summary> summary(UUID project,UUID workflow,UUID owner) {
        projects.findByIdAndUserId(project,owner).orElseThrow(StageReviewService::missing);
        if(!enabled) return List.of();
        return db.query("""
                select b.id,b.status,r.stage,r.number,r.state
                from application_builds b join studio_stage_revisions r on r.build_id=b.id and r.current
                where b.project_id=? and b.workflow_run_id=?
                """,(rs,n)->new Summary(rs.getObject(1,UUID.class),rs.getString(2),TaskStage.valueOf(rs.getString(3)),
                rs.getInt(4),rs.getString(5)),project,workflow);
    }

    @Transactional(readOnly=true)
    public Map<String,Object> details(UUID project,UUID build,UUID owner) {
        var b=owned(project,build,owner,false);
        var response=Map.<String,Object>of("stages",TaskStage.values(),"status",b.status,"history",history(build),"generator",b.generator,
                "decisions",db.queryForList("select action,revision_id,created_at from studio_review_decisions where build_id=? order by created_at",build));
        if(!adaptive(b.generator) || !"RUNNING".equals(b.status)) return response;
        var adaptive=new LinkedHashMap<>(response);
        var active=db.queryForList("""
                select l.artifact_path as file, l.attempt_number as attempt
                from agent_logs l join workflow_tasks t on t.id=l.workflow_task_id
                join studio_stage_revisions r on r.build_id=? and r.stage=t.stage and r.current and r.state='RUNNING'
                where t.workflow_run_id=? and l.artifact_path is not null and strpos(l.message,r.id::text)>0
                order by l.timestamp desc limit 1
                """,build,b.getWorkflowRun().getId());
        adaptive.put("progress",active.isEmpty()?Map.of():active.getFirst());
        return adaptive;
    }
    @Transactional(readOnly=true)
    public JsonNode candidate(UUID project,UUID build,UUID owner,UUID revision,String field) {
        owned(project,build,owner,false);
        var out=output(build,revision);
        if(out==null || field!=null && !out.has(field)) throw missing();
        return field==null?out:out.get(field);
    }
    private JsonNode output(UUID build,UUID revision) {
        return db.query("select output from studio_stage_revisions where build_id=? and id=? and output is not null",
                rs->rs.next()?parse(rs.getString(1)):null,build,revision);
    }
    private static Header current(List<Header> rows,UUID id) {
        return rows.stream().filter(h->h.current && h.id.equals(id)).findFirst()
                .orElseThrow(()->new DuplicateResourceException("Revision has been superseded."));
    }
    private Impact impact(UUID build,List<Header> rows,Header root) {
        Set<UUID> affected=new LinkedHashSet<>(); affected.add(root.id);
        var found=new ArrayList<Header>();
        for(var row:rows.stream().sorted(Comparator.comparing(Header::stage)).toList()) if(row.current && !row.id.equals(root.id)) {
            for(var ref:row.inputs) if(affected.contains(UUID.fromString(ref.required("id").asText()))) {
                affected.add(row.id);found.add(row);break;
            }
        }
        String token=root.id+":"+root.state+found.stream().map(r->"|"+r.id+":"+r.state+":"+r.digest).reduce("",String::concat);
        var artifacts=db.query("select stage_revision_id,artifact_type,output_sha256 from workflow_agent_artifacts where build_id=? and stage_revision_id is not null order by stage_revision_id,artifact_type",
                (rs,n)->new AffectedArtifact(rs.getObject(1,UUID.class),rs.getString(2),rs.getString(3)),build)
                .stream().filter(a->affected.contains(a.revision())).toList();
        return new Impact(List.copyOf(found),artifacts,AgentArtifactStore.sha256(token+artifacts));
    }
    @Transactional(readOnly=true)
    public Impact impact(UUID project,UUID build,UUID owner,UUID revision) {
        owned(project,build,owner,false);
        var rows=history(build);return impact(build,rows,current(rows,revision));
    }
    private void checkHead(ApplicationBuild b) {
        var all=builds.findAllByProjectIdOrderByCreatedDesc(b.project.getId());
        require(all.stream().noneMatch(h->!h.getId().equals(b.id)&&h.getFinished()==null),"Another build is active.");
        UUID published=db.queryForObject("select last_release from studio_reviews where build_id=?",UUID.class,b.id);
        var latest=all.stream().filter(h->h.getNumber()!=null).findFirst();
        require(Objects.equals(latest.map(ApplicationBuildRepository.Info::getId).orElse(null),published==null?b.parentId:published),
                "A newer release exists. Continue from its workspace.");
    }
    @Transactional
    public void decide(UUID project,UUID build,UUID owner,String action,Decision d) {
        var b=owned(project,build,owner,true);
        if(d==null||d.requestId==null||d.revisionId==null) throw new IllegalArgumentException("Decision and revision identities are required.");
        String fingerprint=AgentArtifactStore.sha256(action+json.valueToTree(d));
        var prior=db.queryForList("select fingerprint from studio_review_decisions where build_id=? and request_id=?",String.class,build,d.requestId);
        if(!prior.isEmpty()) {require(prior.getFirst().equals(fingerprint),"Request ID was reused.");return;}
        var rows=history(build);var h=current(rows,d.revisionId);
        require(h.number==d.number && Objects.equals(h.digest,d.digest),"The reviewed revision changed.");
        String feedback=Objects.toString(d.feedback,"").strip();
        if(!feedback.isEmpty()) guard.safe(feedback);
        if(action.equals("resume")||action.equals("reopen")) checkHead(b);
        if(!action.equals("resume")) require(!"CANCELLED".equals(b.status),"Resume the cancelled workspace first.");
        if(!action.equals("reopen")) require(!"COMPLETED".equals(b.status),"The workflow is complete.");
        if(!action.equals("reopen")) require(!h.state.equals("APPROVED"),"This stage has already advanced.");
        switch(action) {
            case "approve" -> {
                require("REVIEW".equals(h.state) && "AWAITING_REVIEW".equals(b.status),"Only validated current output can be approved.");
                verifyInputs(build,h);
                if(NATIVE.equals(b.generator)) {
                    require(Objects.toString(d.feedback,"").isEmpty() && d.impact==null,"Submit feedback using Request Changes before approval.");
                    verifyNative(b,rows,h,true);
                }
                db.update("update studio_stage_revisions set state='APPROVED' where id=?",h.id);
                if(h.stage==TaskStage.DEVOPS) publish(b);
                else enqueue(b,TaskStage.values()[h.stage.ordinal()+1],"");
            }
            case "changes","retry","reopen" -> {
                if(!action.equals("retry") && feedback.isBlank()) throw new IllegalArgumentException("Describe the requested change.");
                if(action.equals("reopen")) {
                    require(h.state.equals("APPROVED"),"Select an approved revision.");
                    var impact=impact(build,rows,h);
                    require(impact.digest.equals(d.impact),"Review the current downstream impact and confirm.");
                    for(var dependent:impact.revisions) supersede(b,dependent);
                    b.finished=null; b.getWorkflowRun().setStatus(WorkflowStatus.RUNNING);
                    b.project.setStatus(ProjectStatus.BUILDING);
                } else if(action.equals("retry")) {
                    require(h.state.equals("FAILED"),"Only failed work can retry.");feedback=h.feedback;
                } else require(h.state.equals("REVIEW") || h.state.equals("FAILED"),"Wait for execution to finish.");
                if(!adaptive(b.generator) && h.stage!=TaskStage.REQUIREMENT && h.stage!=TaskStage.ARCHITECTURE && feedback.toLowerCase(Locale.ROOT)
                        .matches("(?s).*(server.side|postgres|external database|spring boot|rest api|backend service).*"))
                    throw new IllegalArgumentException("Reopen Requirements and Architecture to review the requested server-side scope.");
                if(NATIVE.equals(b.generator) && h.stage.ordinal()>TaskStage.ARCHITECTURE.ordinal() && !feedback.isBlank())
                    throw new IllegalArgumentException("Reopen Requirements or Architecture to change the approved specification.");
                supersede(b,h); enqueue(b,h.stage,feedback);
            }
            case "authorize" -> {
                require(!NATIVE.equals(b.generator)&&"AWAITING_REMOTE".equals(b.status)&&limits.enabled(),"Remote authorization is not pending.");
                db.update("update studio_reviews set remote_consent=true where build_id=?",build);
                b.status="QUEUED";
            }
            case "cancel" -> {
                if(h.state.equals("RUNNING")) markFailed(b,h,"Cancelled during execution.");
                limits.revokeWorkflow(project,b.getWorkflowRun().getId());
                db.update("update studio_reviews set remote_consent=false where build_id=?",build);
                b.status="CANCELLED";b.finished=Instant.now();b.getWorkflowRun().setStatus(WorkflowStatus.CANCELLED);
                b.project.setStatus(builds.findAllByProjectIdOrderByCreatedDesc(project).stream().anyMatch(info->info.getNumber()!=null)
                        ?ProjectStatus.COMPLETED:ProjectStatus.DRAFT);
            }
            case "resume" -> {
                require("CANCELLED".equals(b.status),"Only a cancelled workspace can resume.");
                b.finished=null;b.getWorkflowRun().setStatus(WorkflowStatus.RUNNING);b.project.setStatus(ProjectStatus.BUILDING);
                b.status=switch(h.state){case "REVIEW"->"AWAITING_REVIEW";case "FAILED"->"STAGE_FAILED";default->adaptive(b.generator)&&h.stage==TaskStage.FRONTEND
                        &&source(b,h.id,"recovery")!=null?"QUEUED":queueStatus(b);};
            }
            default -> throw new IllegalArgumentException("Unknown review decision.");
        }
        db.update("insert into studio_review_decisions(build_id,request_id,actor,action,revision_id,fingerprint) values (?,?,?,?,?,?)",
                build,d.requestId,owner,action,h.id,fingerprint);
    }
    @Transactional
    public void recover(UUID project,UUID build,UUID owner,Recover request) {
        var b=owned(project,build,owner,true);
        require(adaptive(b.generator),"Source recovery is available only in AIS.");
        if(request==null || request.requestId==null || request.revisionId==null)
            throw new IllegalArgumentException("Recovery and revision identities are required.");
        validateRecoveryFile(request.app);
        validateRecoveryFile(request.styles);
        String fingerprint=AgentArtifactStore.sha256("recover"+json.valueToTree(request));
        var prior=db.queryForList("select fingerprint from studio_review_decisions where build_id=? and request_id=?",
                String.class,build,request.requestId);
        if(!prior.isEmpty()) {
            require(prior.getFirst().equals(fingerprint),"Request ID was reused.");
            return;
        }
        checkHead(b);
        var h=current(history(build),request.revisionId);
        require(h.stage==TaskStage.FRONTEND && h.number==request.number && "FAILED".equals(h.state)
                && "STAGE_FAILED".equals(b.status),"Select the current failed Frontend revision.");
        verifyInputs(build,h);
        var checkpoint=source(b,h.id,"compiled");
        String app=request.app==null && checkpoint!=null?checkpoint.app:request.app;
        String styles=request.styles==null && request.app==null && checkpoint!=null?checkpoint.styles:request.styles;
        if(app==null) throw new IllegalArgumentException("Upload App.tsx because this revision has no compiled App checkpoint.");

        supersede(b,h);
        UUID revision=enqueue(b,TaskStage.FRONTEND,h.feedback);
        saveCandidate(b,revision,"recovery","App.tsx",app);
        if(styles!=null) saveCandidate(b,revision,"recovery","styles.css",styles);
        b.status="QUEUED"; // Recovery does not dispatch any inference.
        db.update("insert into studio_review_decisions(build_id,request_id,actor,action,revision_id,fingerprint) values (?,?,?,'recover',?,?)",
                build,request.requestId,owner,h.id,fingerprint);
    }

    private void validateRecoveryFile(String content) {
        if(content==null) return;
        if(content.isBlank() || content.length()>32000 || content.indexOf(0)>=0 ||
                content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>32000)
            throw new IllegalArgumentException("Each recovery file must be nonempty UTF-8 source of at most 32,000 bytes.");
        ProductInput.rejectMetadata(content);
    }

    private static String candidatePath(UUID revision,String kind,String name) {
        return "ais/"+kind+"/"+revision+"/"+name;
    }

    private RecoverySource source(ApplicationBuild build,UUID revision,String kind) {
        var rows=candidateFiles.findByProjectIdAndWorkflowRunId(build.project.getId(),build.getWorkflowRun().getId());
        String app=null,styles=null;
        for(var file:rows) {
            if(file.getPath().equals(candidatePath(revision,kind,"App.tsx"))) app=file.getContent();
            if(file.getPath().equals(candidatePath(revision,kind,"styles.css"))) styles=file.getContent();
        }
        return app==null?null:new RecoverySource(app,styles);
    }

    private void saveCandidate(ApplicationBuild build,UUID revision,String kind,String name,String content) {
        String path=candidatePath(revision,kind,name);
        var file=candidateFiles.findByProjectIdAndPath(build.project.getId(),path).orElseGet(()->{
            var created=new GeneratedFile(build.project,path,name.endsWith(".tsx")?"tsx":"css",content,1);
            created.setWorkflowRun(build.getWorkflowRun());
            return created;
        });
        require(file.getWorkflowRun().getId().equals(build.getWorkflowRun().getId()),"Candidate scope changed.");
        file.setContent(content);
        candidateFiles.save(file);
    }

    @Transactional
    public void checkpointCompiled(Work work,String name,String content) {
        require(work.adaptive && work.revision.stage==TaskStage.FRONTEND &&
                Set.of("App.tsx","styles.css").contains(name),"Invalid AIS checkpoint.");
        var b=executing(work);
        require(b!=null,"Stage dispatch is no longer current.");
        saveCandidate(b,work.revision.id,"compiled",name,content);
    }

    private void supersede(ApplicationBuild b,Header h) {
        db.update("update studio_stage_revisions set current=false where id=?",h.id);
        task(b,h.stage).setStatus(TaskStatus.WAITING);
    }
    private WorkflowTask task(ApplicationBuild b,TaskStage stage) {
        return tasks.findByWorkflowRunIdAndStage(b.getWorkflowRun().getId(),stage).orElseThrow();
    }
    private boolean remoteConsent(UUID build) {
        return Boolean.TRUE.equals(db.queryForObject("select remote_consent from studio_reviews where build_id=?",Boolean.class,build));
    }
    private String queueStatus(ApplicationBuild b) {
        return !NATIVE.equals(b.generator)&&limits.enabled()&&!remoteConsent(b.id)?"AWAITING_REMOTE":"QUEUED";
    }
    private JsonNode dependencies(List<Header> rows,TaskStage stage) {
        var inputs=json.createArrayNode();
        Set<TaskStage> required=EnumSet.noneOf(TaskStage.class);
        for(var type:Type.values()) if(type.producer==stage)
            type.requires.stream().map(t->t.producer).filter(s->s!=stage).forEach(required::add);
        // Scheduling is sequential even where the artifact graph has non-adjacent edges.
        for(var earlier:TaskStage.values()) if(earlier.ordinal()<stage.ordinal()) {
            var head=rows.stream().filter(r->r.current&&r.stage==earlier&&r.state.equals("APPROVED")).findFirst()
                    .orElseThrow(()->new DuplicateResourceException("Upstream approval is missing."));
            if(required.contains(earlier)) inputs.addObject().put("id",head.id.toString()).put("digest",head.digest);
        }
        return inputs;
    }
    private UUID enqueue(ApplicationBuild b,TaskStage stage,String feedback) {
        var rows=history(b.id);
        var inputs=dependencies(rows,stage);
        int number=1+rows.stream().filter(h->h.stage==stage).mapToInt(Header::number).max().orElse(0);
        UUID revision=UUID.randomUUID();
        db.update("insert into studio_stage_revisions(id,build_id,stage,number,state,feedback,inputs) values (?,?,?,?,'QUEUED',?,?::jsonb)",
                revision,b.id,stage.name(),number,feedback,inputs.toString());
        b.status=queueStatus(b);
        return revision;
    }
    private void verifyInputs(UUID build,Header h) {
        var rows=history(build);
        for(var ref:h.inputs) {
            var input=current(rows,UUID.fromString(ref.required("id").asText()));
            require(input.state.equals("APPROVED")&&input.digest.equals(ref.required("digest").asText()),"Upstream approval changed.");
        }
        for(var stage:TaskStage.values()) if(stage.ordinal()<h.stage.ordinal())
            require(rows.stream().anyMatch(r->r.current&&r.stage==stage&&r.state.equals("APPROVED")),"Upstream stage unavailable.");
    }
    private JsonNode binding(AgentArtifactStore.Scope scope, Header h, Map<Type,Ref> refs) {
        var bound=json.createObjectNode().put("project",scope.project().toString()).put("workflow",scope.workflow().toString())
                .put("build",scope.build().toString()).put("revision",h.id.toString()).put("stage",h.stage.name()).put("number",h.number);
        bound.set("inputs",h.inputs);
        var handoffs=bound.putObject("handoffs");
        for(var type:Type.values()) if(type.producer==h.stage) {
            var ref=refs.get(type);
            handoffs.putObject(type.name()).put("id",ref.id().toString()).put("digest",ref.sha256());
        }
        return bound;
    }

    private void verifyReceipt(AgentArtifactStore.Scope scope,Header h) {
        var matches=db.query("""
                select request_id,fingerprint from studio_review_decisions
                where build_id=? and actor=? and action='approve' and revision_id=?
                """,(rs,n)->{
            var id=rs.getObject(1,UUID.class);
            for(String feedback:new String[]{null,""}) {
                var decision=new Decision(id,h.id,h.number,h.digest,feedback,null);
                if(AgentArtifactStore.sha256("approve"+json.valueToTree(decision)).equals(rs.getString(2))) return true;
            }
            return false;
        },scope.build(),scope.owner(),h.id);
        require(matches.equals(List.of(true)),"Missing or invalid approval receipt.");
    }

    // A stage digest binds the reviewed document to its exact typed handoffs.
    // Reconstruct the graph from current revisions, never from a latest-by-type query.
    private Map<TaskStage,JsonNode> verifyNative(ApplicationBuild b,List<Header> rows,Header target,boolean approving) {
        var scope=new AgentArtifactStore.Scope(b.project.getUser().getId(),b.project.getId(),b.id,b.getWorkflowRun().getId());
        var refs=new EnumMap<Type,Ref>(Type.class);
        var documents=new EnumMap<TaskStage,JsonNode>(TaskStage.class);
        for(var stage:TaskStage.values()) {
            var h=rows.stream().filter(r->r.current&&r.stage==stage).findFirst().orElseThrow(StageReviewService::missing);
            require(dependencies(rows,stage).equals(h.inputs),"Invalid dependency references.");
            if(stage==target.stage && !approving) break;
            if(stage!=target.stage) verifyReceipt(scope,h);
            var content=output(b.id,h.id);
            require(content!=null && AgentArtifactStore.sha256(content.toString()).equals(h.digest),"Invalid stage digest.");
            for(var type:Type.values()) if(type.producer==stage) {
                var found=db.query("""
                        select id,output_sha256 from workflow_agent_artifacts
                        where build_id=? and workflow_run_id=? and stage_revision_id=? and artifact_type=?
                        """,(rs,n)->new Ref(rs.getObject(1,UUID.class),type,rs.getString(2)),b.id,scope.workflow(),h.id,type.file);
                require(found.size()==1,"Missing revision handoff.");
                var ref=found.getFirst();
                var entry=artifacts.read(scope,ref);
                require(entry.method()==Method.DETERMINISTIC && entry.validation()!=Validation.FAILED &&
                        entry.inputs().equals(type.requires.stream().sorted().map(refs::get).toList()),"Invalid upstream artifact.");
                if(entry.output() instanceof Requirements req) {
                    require(req.unsupported().isEmpty(),"Resolve unsupported or ambiguous requirements before approval.");
                    var draft=content.required("requirements");
                    if(draft.path("version").asInt()==2 || req.criteria().getLast().startsWith("registry-sha256="))
                        require(req.criteria().getLast().equals("registry-sha256="+AgentArtifactStore.sha256(draft.toString())),
                                "Registry requirements changed. Request a new revision.");
                }
                if(entry.output() instanceof Specification spec)
                    require(scope.project().toString().equals(content.path("specification").path("key").asText())
                            && h.inputs.get(0).equals(content.path("requirementRef"))
                            && spec.specificationHash().equals(content.path("specificationHash").asText())
                            && spec.specificationHash().equals(AgentArtifactStore.sha256(content.path("specification").toString())),
                            "Invalid architecture specification.");
                if(entry.output() instanceof Source source)
                    require(source.equals(ReviewStageRunner.manifest(content.required("source")))
                            && h.inputs.get(0).equals(content.path("architectureRef"))
                            && documents.get(TaskStage.ARCHITECTURE).required("specificationHash").equals(content.path("specificationHash")),
                            "Source or specification changed.");
                refs.put(type,ref);
            }
            require(binding(scope,h,refs).equals(content.path("binding")),"Revision binding changed.");
            documents.put(stage,content);
            if(stage==target.stage) break;
        }
        return documents;
    }

    @Transactional(readOnly=true)
    public void verifyNativeWork(Work w) {
        verifySnapshot(w,owned(w.scope.project(),w.scope.build(),w.scope.owner(),false));
    }
    private void verifySnapshot(Work w,ApplicationBuild b) {
        var rows=history(b.id);
        var h=current(rows,w.revision.id);
        require(NATIVE.equals(b.generator) && !w.remote && "RUNNING".equals(b.status) && "RUNNING".equals(h.state)
                && w.scope.workflow().equals(b.getWorkflowRun().getId()) && h.stage==w.revision.stage
                && h.number==w.revision.number && h.inputs.equals(w.revision.inputs) && h.feedback.equals(w.revision.feedback)
                && verifyNative(b,rows,h,false).equals(w.approved),"Native stage inputs changed.");
    }

    private JsonNode previous(UUID build,Header h) {
        return db.query("select output from studio_stage_revisions where build_id=? and stage=? and number<? and output is not null order by number desc limit 1",
                rs->rs.next()?parse(rs.getString(1)):null,build,h.stage.name(),h.number);
    }
    @Transactional
    public Work claim() {
        var ids=db.queryForList("""
                select b.id from application_builds b join studio_reviews s on s.build_id=b.id
                where b.finished is null and b.status in ('RUNNING','QUEUED')
                order by b.created limit 1 for update of b skip locked
                """,UUID.class);
        if(ids.isEmpty()) return null;
        var b=builds.findById(ids.getFirst()).orElseThrow();
        var rows=history(b.id);
        var h=rows.stream().filter(r->r.current&&(r.state.equals("QUEUED")||r.state.equals("RUNNING"))).findFirst().orElseThrow();
        if(h.state.equals("RUNNING")) {
            markFailed(b,h,"Worker interrupted. Retry this stage to continue.");return null;
        }
        var recovery=adaptive(b.generator)&&h.stage==TaskStage.FRONTEND?source(b,h.id,"recovery"):null;
        if(recovery==null && queueStatus(b).equals("AWAITING_REMOTE")) {b.status="AWAITING_REMOTE";return null;}
        boolean nativeReview=NATIVE.equals(b.generator);
        if(!nativeReview) verifyInputs(b.id,h);
        b.status="RUNNING";
        var task=task(b,h.stage);
        task.setStatus(TaskStatus.RUNNING);
        db.update("update studio_stage_revisions set state='RUNNING' where id=?",h.id);
        var approved=new EnumMap<TaskStage,JsonNode>(TaskStage.class);
        rows.stream().filter(r->r.current&&r.state.equals("APPROVED")).forEach(r->approved.put(r.stage,output(b.id,r.id)));
        var scope=new AgentArtifactStore.Scope(b.project.getUser().getId(),b.project.getId(),b.id,b.getWorkflowRun().getId());
        // Materialize the task context before returning the connection to the pool.
        task.getWorkflowRun().getProject().getDescription();
        var previous=previous(b.id,h);
        if(previous==null && h.stage==TaskStage.FRONTEND && b.parentId!=null) {
            previous=json.createObjectNode().set("source",parse(builds.findById(b.parentId).orElseThrow().files));
        }
        return new Work(scope,h,task,b.prompt,previous,approved,recovery==null&&!nativeReview&&limits.enabled()&&remoteConsent(b.id),
                nativeReview?GenerationPolicy.NATIVE:GenerationPolicy.ADVANCED,adaptive(b.generator),recovery);
    }
    @Transactional(readOnly=true)
    public void requireRunning(Work w) {
        boolean live=Boolean.TRUE.equals(db.queryForObject("""
                select exists(select 1 from studio_stage_revisions r join application_builds b on b.id=r.build_id
                where r.id=? and r.build_id=? and r.current and r.state='RUNNING' and b.status='RUNNING')
                """,Boolean.class,w.revision.id,w.scope.build()));
        require(live,"Stage dispatch is no longer current.");
    }
    private ApplicationBuild executing(Work w) {
        var b=builds.lockForCancellation(w.scope.project(),w.scope.build()).orElseThrow();
        if(!"RUNNING".equals(b.status)) return null;
        return history(b.id).stream().anyMatch(h->h.current&&h.id.equals(w.revision.id)&&h.state.equals("RUNNING"))?b:null;
    }
    @Transactional
    public void finish(Work w,ReviewStageRunner.Result result) {
        var b=executing(w);if(b==null)return;
        var h=w.revision;
        verifyInputs(b.id,h);
        if(w.policy==GenerationPolicy.NATIVE) {
            verifySnapshot(w,b);
            require(result.usage()==null && result.tokens()==0,"Unexpected inference in Native generation.");
        }
        var task=task(b,h.stage);
        boolean deferred=task.canDefer() && (!w.adaptive() || !w.approved().get(TaskStage.ARCHITECTURE).path("storage").asText().equals("sqlite"));
        if(deferred) {task.setStatus(TaskStatus.DEFERRED);tasks.flush();}
        var refs=new EnumMap<Type,Ref>(Type.class);
        for(var ref:h.inputs) {
            UUID revision=UUID.fromString(ref.required("id").asText());
            db.query("select id,artifact_type,output_sha256 from workflow_agent_artifacts where stage_revision_id=?",
                    rs->{String file=rs.getString(2); Type type=Arrays.stream(Type.values()).filter(t->t.file.equals(file)).findFirst().orElseThrow();
                         refs.put(type,new Ref(rs.getObject(1,UUID.class),type,rs.getString(3)));},revision);
        }
        for(var type:Type.values()) if(type.producer==h.stage) {
            var usage=result.usage();
            var entry=new Entry(type,type.requires.stream().sorted().map(refs::get).toList(),result.handoffs().get(type),
                    usage!=null?Method.AI_ASSISTED:w.recovery()!=null?Method.RESTORED:Method.DETERMINISTIC,deferred?Validation.DEFERRED:Validation.PASSED,
                    h.created,Instant.now(),deferred?Diagnostic.BROWSER_ONLY:type==Type.DELIVERY?Diagnostic.DEPLOYMENT_DEFERRED:null,usage);
            refs.put(type,artifacts.append(w.scope,task.getId(),entry,h.id));
        }
        if(w.policy==GenerationPolicy.NATIVE) result.content().set("binding",binding(w.scope,h,refs));
        String content=result.content().toString();
        db.update("update studio_stage_revisions set state='REVIEW',output=?,digest=?,finished_at=now() where id=?",
                content,AgentArtifactStore.sha256(content),h.id);
        task.setStatus(deferred?TaskStatus.DEFERRED:TaskStatus.COMPLETED);
        b.status="AWAITING_REVIEW";
        // ReviewUsage already committed provider events, including rejected attempts.
    }
    @Transactional
    public void fail(Work w,String message) {
        var b=executing(w);if(b!=null) markFailed(b,w.revision,message);
    }
    private void markFailed(ApplicationBuild b,Header h,String message) {
        db.update("update studio_stage_revisions set state='FAILED',diagnostic=?,finished_at=now() where id=?",message,h.id);
        task(b,h.stage).setStatus(TaskStatus.FAILED);
        b.status="STAGE_FAILED";
    }
    private void publish(ApplicationBuild b) {
        var rows=history(b.id);
        var approved=new EnumMap<TaskStage,JsonNode>(TaskStage.class);
        rows.stream().filter(r->r.current&&r.state.equals("APPROVED")).forEach(r->{verifyInputs(b.id,r);approved.put(r.stage,output(b.id,r.id));});
        require(approved.size()==TaskStage.values().length,"All eight approvals are required.");
        var frontend=approved.get(TaskStage.FRONTEND);var design=approved.get(TaskStage.ARCHITECTURE);
        boolean nativeReview=NATIVE.equals(b.generator);
        JsonNode spec=nativeReview?design.required("specification"):agentSpecification(b,design,frontend,approved);
        if(nativeReview) {
            require(frontend.required("specificationHash").equals(design.required("specificationHash")),
                    "Reviewed specification changed.");
            require(AgentArtifactStore.sha256(frontend.required("preview").toString()).equals(
                    approved.get(TaskStage.DEVOPS).required("delivery").required("previewHash").asText()),"Preview digest changed.");
        }
        var head=builds.findAllByProjectIdOrderByCreatedDesc(b.project.getId()).stream().filter(v->v.getNumber()!=null).findFirst();
        var release=new ApplicationBuild();
        release.project=b.project;release.parentId=head.map(ApplicationBuildRepository.Info::getId).orElse(null);
        release.number=head.map(v->v.getNumber()+1).orElse(1);release.specification=spec.toString();
        release.prompt=b.prompt;release.generator=nativeReview?"Native · Approved specification":
                adaptive(b.generator)?b.generator.substring(PREFIX.length()):b.generator.contains("Mock")?"Mock inference · Agent Development":"AI Agent Development";
        var delivered=adaptive(b.generator)?AdaptiveStudio.deliverySource(frontend,design.path("storage").asText().equals("sqlite")):frontend.required("source");
        release.files=delivered.toString();release.preview=frontend.required("preview").toString();
        var prior=head.map(v->parse(builds.findById(v.getId()).orElseThrow().files)).orElse(json.createObjectNode());
        release.changed=StudioService.changes(delivered,prior).toString();
        try {release.archive=StudioCompiler.archive(delivered);} catch(java.io.IOException e){throw new IllegalStateException("ZIP verification failed.",e);}
        require(AgentArtifactStore.sha256(release.archive).equals(approved.get(TaskStage.DEVOPS).path("delivery").path("archiveHash").asText()),"Delivery digest changed.");
        release.status="COMPLETED";release.finished=Instant.now();release.summary="Approved after eight stage reviews.";
        release.tokens=b.tokens;release.attempts=b.attempts;
        builds.saveAndFlush(release);
        db.update("update studio_reviews set last_release=? where build_id=?",release.id,b.id);
        b.finished=release.finished;b.status="COMPLETED";b.getWorkflowRun().setStatus(WorkflowStatus.COMPLETED);
        b.project.setStatus(ProjectStatus.COMPLETED);
    }

    private JsonNode agentSpecification(ApplicationBuild b,JsonNode design,JsonNode frontend,Map<TaskStage,JsonNode> approved) {
        var spec=json.createObjectNode().put("agentSource",true)
                .put("mock",b.generator.contains("Mock")||AIS_MOCK.equals(b.generator)).put("purpose",b.prompt);
        spec.setAll((com.fasterxml.jackson.databind.node.ObjectNode)design);
        spec.set("criteria",json.valueToTree(WebsiteBrief.labels((com.fasterxml.jackson.databind.node.ObjectNode)design.required("requirements"))));
        spec.set("modules",json.valueToTree(WebsiteBrief.labels((com.fasterxml.jackson.databind.node.ObjectNode)design.required("architecture"))));
        spec.putArray("limitations").add(adaptive(b.generator)&&design.path("storage").asText().equals("sqlite")
                ?"Single-user loopback SQLite server. Deployment deferred.":"Browser only. Deployment deferred.");
        spec.set("review",approved.get(TaskStage.CODE_REVIEW).required("review"));
        spec.set("inferredFiles",frontend.required("inferredFiles"));
        if(frontend.has("provenance")) spec.set("provenance",frontend.required("provenance"));
        return spec;
    }
}
