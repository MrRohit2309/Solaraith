package com.solaraith.backend.service;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.*;
import com.solaraith.backend.entity.*;
import com.solaraith.backend.exception.*;
import com.solaraith.backend.repository.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;

@Service
public class StudioService {
    public enum Mode { AGENTS, RULES }
    public record Request(UUID parent, UUID restore, String prompt, boolean ai, Mode mode) {
        public Request(UUID parent, UUID restore, String prompt, boolean ai) { this(parent,restore,prompt,ai,null); }
    }
    public record Submission(UUID id, UUID workflowRunId, String status, boolean authorizationRequired) {}
    public record RemoteAuthorization(boolean approveRemote) {}
    private record Attempt(UUID project, UUID user, UUID id, UUID workflowId, String name,
            boolean authorizationRequired, GenerationPolicy policy) {}
    private final ProjectRepository projects;
    private final ApplicationBuildRepository builds;
    private final TransactionTemplate tx;
    private final Executor executor;
    private final ObjectMapper mapper;
    private final StudioCompiler compiler;
    private final Environment env;
    private final RemoteGenerationLimits limits;
    private final AiService ai;
    private final ProductInput guard;
    private final StudioWorkflowService workflow;
    private final StudioWorkflowExecutionService workflowExecution;
    private final ConcurrentMap<UUID,Thread> workers=new ConcurrentHashMap<>();

    @Autowired
    public StudioService(ProjectRepository projects, ApplicationBuildRepository builds, TransactionTemplate tx,
            @Qualifier("workflowTaskExecutor") Executor executor, ObjectMapper mapper, StudioCompiler compiler,
            Environment env, RemoteGenerationLimits limits, AiService ai, ProductInput guard,
            StudioWorkflowService workflow, StudioWorkflowExecutionService workflowExecution) {
        this.projects=projects; this.builds=builds; this.tx=tx; this.executor=executor; this.mapper=mapper;
        this.compiler=compiler; this.env=env; this.limits=limits; this.ai=ai; this.guard=guard;
        this.workflow=workflow; this.workflowExecution=workflowExecution;
    }

    StudioService(ProjectRepository projects, ApplicationBuildRepository builds, TransactionTemplate tx,
            Executor executor, ObjectMapper mapper, StudioCompiler compiler, Environment env,
            RemoteGenerationLimits limits, AiService ai, ProductInput guard) {
        this(projects,builds,tx,executor,mapper,compiler,env,limits,ai,guard,null,null);
    }

    private static ResourceNotFoundException missing() {return new ResourceNotFoundException("Project or version unavailable.");}
    private boolean orchestrationEnabled() {
        boolean enabled=env.getProperty("app.studio.orchestration.enabled",Boolean.class,false);
        if(enabled && (workflow==null || workflowExecution==null))
            throw new IllegalStateException("Studio orchestration is not configured.");
        return enabled;
    }
    private Project owned(UUID id, UUID user) {return projects.findByIdAndUserId(id,user).orElseThrow(StudioService::missing);}
    private ApplicationBuild release(UUID project, UUID id) {
        return builds.findByProjectIdAndId(project,id).filter(b->b.number!=null).orElseThrow(StudioService::missing);
    }
    public List<ApplicationBuildRepository.Info> history(UUID project, UUID user) {
        owned(project,user);
        return builds.findAllByProjectIdOrderByCreatedDesc(project);
    }
    public ApplicationBuild get(UUID project, UUID id, UUID user) {
        owned(project,user);
        return release(project,id);
    }

    public UUID submit(UUID project, UUID user, Request request) {
        return submitWithStatus(project,user,request).id();
    }

    public Submission submitWithStatus(UUID project, UUID user, Request request) {
        Attempt attempt=tx.execute(status->{
            var p=projects.lockOwned(project,user).orElseThrow(StudioService::missing);
            boolean orchestration=orchestrationEnabled();
            boolean agent=request.mode()==Mode.AGENTS;
            if(agent && request.ai()) throw new IllegalArgumentException("Select one generation approach.");
            if(request.mode()!=null && (request.restore()!=null || (!agent && !request.ai()))) orchestration=false;
            if(agent && request.restore()==null && !orchestration)
                throw new IllegalArgumentException("AI Agent Development requires Studio orchestration. Enable it or select Rule-Based Studio.");
            boolean remote=limits.enabled() && (request.mode()==null || agent || request.ai()) && (request.mode()==null || request.restore()==null);
            if(remote && !orchestration)
                throw new IllegalStateException("Remote-enabled Studio builds require workflow orchestration.");
            var history=builds.findAllByProjectIdOrderByCreatedDesc(project);
            if(history.stream().anyMatch(row->row.getFinished()==null))
                throw new DuplicateResourceException("A build is already running.");
            if(request.restore()==null && history.stream().anyMatch(row->StageReviewService.NATIVE.equals(row.getGenerator())))
                throw new DuplicateResourceException("Reopen the Native review workspace to change the approved specification.");
            var current=history.stream().filter(row->row.getNumber()!=null).findFirst().orElse(null);
            if(!Objects.equals(request.parent(),current==null?null:current.getId()))
                throw new DuplicateResourceException("The active version changed. Refresh before modifying.");
            if(current!=null && request.restore()==null && current.getSpecification()!=null &&
                    parse(current.getSpecification()).path("agentSource").asBoolean()!=agent)
                throw new IllegalArgumentException("Keep the current version’s generation mode when modifying it.");
            var next=new ApplicationBuild();
            next.project=p;
            next.parentId=request.parent();
            next.restoredFrom=request.restore();
            next.prompt=request.restore()==null?request.prompt():"Restore v1."+(release(project,request.restore()).number-1);
            guard.safe(next.prompt);
            guard.safe(p.getName());
            next.generator=request.restore()!=null?"Restore":agent?
                    (env.getProperty("SOLARAITH_MOCK_INFERENCE",Boolean.class,false)?"Mock inference · Agent Development":"AI Agent Development"):
                    request.ai()?"AI specification":"Local rules";
            if(request.ai() && request.restore()==null)
                next.allowance=Math.clamp(env.getProperty(current==null?"SOLARAITH_INITIAL_REQUESTS":"SOLARAITH_CHANGE_REQUESTS",Integer.class,1),0,4);
            if (!p.isStudio()) throw new IllegalArgumentException("Start a versioned project before submitting changes.");
            boolean authorizationRequired=orchestration&&remote;
            if(orchestration) {
                if(authorizationRequired) workflow.prepare(p,next);
                else workflow.create(p,next);
            }
            next.status=authorizationRequired?"PREPARED":"QUEUED";
            p.setStatus(ProjectStatus.BUILDING);
            builds.saveAndFlush(next);
            return new Attempt(project,user,next.id,
                    next.getWorkflowRun()==null?null:next.getWorkflowRun().getId(),p.getName(),authorizationRequired,
                    GenerationPolicy.studio(orchestration,authorizationRequired,request.ai() && request.restore()==null));
        });
        if(!attempt.authorizationRequired()) enqueue(attempt);
        return new Submission(attempt.id(),attempt.workflowId(),
                attempt.authorizationRequired()?"PREPARED":"QUEUED",attempt.authorizationRequired());
    }

    public Submission authorizeAndStart(UUID project, UUID id, UUID user, RemoteAuthorization authorization) {
        if(authorization==null || !authorization.approveRemote())
            throw new IllegalArgumentException("Explicit remote authorization is required to start this workflow.");
        var approved=new java.util.concurrent.atomic.AtomicReference<UUID>();
        Attempt attempt;
        try {
            attempt=tx.execute(status->{
                var p=projects.lockOwned(project,user).orElseThrow(StudioService::missing);
                if(!limits.enabled())
                    throw RemoteGenerationLimits.rejection("DISABLED","Remote generation is disabled.");
                var scope=builds.findCancellationScopeById(id)
                        .filter(value->project.equals(value.getProjectId()))
                        .orElseThrow(StudioService::missing);
                UUID workflowId=scope.getWorkflowRunId();
                if(workflowId==null) throw StudioService.missing();
                workflow.lockForUpdate(workflowId);
                var build=builds.lockForCancellation(project,id).orElseThrow(StudioService::missing);
                if(!build.active() || !"PREPARED".equals(build.status)
                        || build.getWorkflowRun()==null || !workflowId.equals(build.getWorkflowRun().getId()))
                    throw new DuplicateResourceException("This prepared workflow can no longer be started.");
                if(workflow.planningCompleted(workflowId)) limits.approveRecovery(project,workflowId);
                else limits.approveWorkflow(project,workflowId);
                approved.set(workflowId);
                build.status="QUEUED";
                builds.saveAndFlush(build);
                workflow.activate(workflowId);
                return new Attempt(project,user,id,workflowId,p.getName(),false,
                        GenerationPolicy.studio(true,true,"AI specification".equals(build.generator)));
            });
        } catch(RuntimeException failure) {
            UUID workflowId=approved.get();
            if(workflowId!=null) limits.clearWorkflowAuthorization(project,workflowId);
            throw failure;
        }
        enqueue(attempt);
        return new Submission(attempt.id(),attempt.workflowId(),"QUEUED",false);
    }

    public Submission prepareFrontendRecovery(UUID project,UUID id,UUID user) {
        record Recovery(Attempt attempt, boolean authorizationRequired) {}
        Recovery prepared=tx.execute(status->{
            var p=projects.lockOwned(project,user).orElseThrow(StudioService::missing);
            if(!orchestrationEnabled())
                throw new DuplicateResourceException("AI Frontend recovery requires automatic Studio orchestration. Interactive runs use stage review.");
            var scope=builds.findCancellationScopeById(id).filter(row->project.equals(row.getProjectId()))
                    .orElseThrow(StudioService::missing);
            UUID workflowId=scope.getWorkflowRunId();
            if(workflowId==null) throw missing();
            workflow.lockForUpdate(workflowId);
            var build=builds.lockForCancellation(project,id).orElseThrow(StudioService::missing);
            if(build.active() || build.number!=null || build.generator==null
                    || !build.generator.endsWith("Agent Development")
                    || !Set.of("FAILED","BLOCKED").contains(build.status))
                throw new IllegalArgumentException("Only failed AI Frontend builds can resume.");
            var history=builds.findAllByProjectIdOrderByCreatedDesc(project);
            if(history.stream().anyMatch(row->row.getFinished()==null))
                throw new DuplicateResourceException("Another build is active.");
            var head=history.stream().filter(row->row.getNumber()!=null).findFirst().orElse(null);
            if(!Objects.equals(build.parentId,head==null?null:head.getId()))
                throw new DuplicateResourceException("The active release changed.");
            workflowExecution.verifyFrontendRecovery(user,project,build);
            workflow.prepareFrontendRecovery(workflowId);
            boolean authorizationRequired=limits.enabled();
            build.finished=null;
            build.status=authorizationRequired?"PREPARED":"QUEUED";
            build.summary="Frontend recovery prepared. Previous diagnostics retained in workflow logs.";
            p.setStatus(ProjectStatus.BUILDING);
            builds.saveAndFlush(build);
            if(!authorizationRequired) workflow.activate(workflowId);
            return new Recovery(new Attempt(project,user,id,workflowId,p.getName(),authorizationRequired,GenerationPolicy.ADVANCED),
                    authorizationRequired);
        });
        if(!prepared.authorizationRequired()) enqueue(prepared.attempt());
        return new Submission(id,prepared.attempt().workflowId(),
                prepared.authorizationRequired()?"PREPARED":"QUEUED",prepared.authorizationRequired());
    }

    private void enqueue(Attempt attempt) {
        UUID scope=attempt.workflowId()==null?attempt.project():attempt.workflowId();
        try {
            executor.execute(()->limits.withinWorkflow(attempt.project(),scope,attempt.policy(),()->execute(attempt)));
        } catch(RejectedExecutionException busy) {
            if(attempt.workflowId()!=null) limits.clearWorkflowAuthorization(attempt.project(),attempt.workflowId());
            fail(attempt.id(),"BLOCKED","Build queue full. Retry later.");
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    public void recover() {
        for(UUID id:builds.unfinished()) fail(id,"FAILED","Interrupted by server restart. Retry to continue.");
    }

    public void cancel(UUID project, UUID id, UUID user) {
        owned(project,user);
        // Serialize with progress updates. A later stale save cannot resurrect this attempt.
        tx.executeWithoutResult(status -> {
            var scope=builds.findCancellationScopeById(id).filter(value->project.equals(value.getProjectId()))
                    .orElseThrow(StudioService::missing);
            UUID workflowId=scope.getWorkflowRunId();
            if(workflowId!=null) workflow.lockForUpdate(workflowId);
            var b=builds.lockForCancellation(project,id).orElseThrow(StudioService::missing);
            if(b.generator != null && b.generator.startsWith("Interactive")) throw new DuplicateResourceException("Use the review workspace to cancel.");
            if(!b.active()) throw new DuplicateResourceException("Already finished.");
            if(workflowId!=null) limits.revokeWorkflow(project,workflowId);
            finishFailure(b,"CANCELLED","Cancelled by user.");
            if(workflowId!=null) workflow.fail(workflowId,true);
        });
        workers.computeIfPresent(id,(key,thread)->{thread.interrupt();return thread;});
    }

    private void fail(UUID id,String state,String message) {
        fail(id,state,message,null);
    }

    private void fail(UUID id,String state,String message,ApplicationBuild measured) {
        tx.executeWithoutResult(status->{
            var scope=builds.findCancellationScopeById(id).orElse(null);
            if(scope==null) return;
            UUID workflowId=scope.getWorkflowRunId();
            UUID projectId=scope.getProjectId();
            if(workflowId!=null) workflow.lockForUpdate(workflowId);
            var b=builds.lockForCancellation(projectId,id).orElse(null);
            if(b==null || !b.active()) return;
            if(workflowId!=null) limits.revokeWorkflow(projectId,workflowId);
            if(measured!=null && measured.generator!=null && measured.generator.endsWith("Agent Development")) {
                b.attempts=measured.attempts;
                b.tokens=measured.tokens;
            }
            finishFailure(b,state,message);
            if(workflowId!=null) workflow.fail(workflowId,false);
        });
    }

    private void finishFailure(ApplicationBuild b,String state,String message) {
        b.finished=Instant.now(); b.status=state; b.summary=message;
        ArrayNode stages=(ArrayNode)parse(b.stages);
        if(!stages.isEmpty() && !stages.get(stages.size()-1).has("end"))
            ((ObjectNode)stages.get(stages.size()-1)).put("end",System.currentTimeMillis()).put("status",state).put("log",message);
        b.stages=stages.toString();
        b.project.setStatus(b.parentId==null?ProjectStatus.FAILED:ProjectStatus.COMPLETED);
    }
    private JsonNode parse(String text) {
        try {return mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readTree(text);}
        catch(Exception invalid) {throw new IllegalArgumentException("Invalid structured response.");}
    }
    private void stage(ApplicationBuild b,String name,String log) {
        if(Thread.currentThread().isInterrupted()) throw new CancellationException();
        ArrayNode stages=(ArrayNode)parse(b.stages);
        if(log==null) stages.addObject().put("name",name).put("start",System.currentTimeMillis()).put("status","RUNNING");
        else {
            ObjectNode row=null;
            for(int i=stages.size()-1;i>=0;i--) {
                var item=(ObjectNode)stages.get(i);
                if(name.equals(item.path("name").asText()) && !item.has("end")) {row=item;break;}
            }
            if(row==null) row=stages.addObject().put("name",name).put("start",System.currentTimeMillis());
            row.put("end",System.currentTimeMillis()).put("log",log)
                    .put("status",name.equals("Backend") || name.equals("Database")?"DEFERRED":"COMPLETED");
        }
        b.stages=stages.toString();
        b.status="RUNNING";
        b.revision=builds.saveAndFlush(b).revision;
    }

    private void execute(Attempt attempt) {
        UUID project=attempt.project(), user=attempt.user(), id=attempt.id(), workflowId=attempt.workflowId();
        workers.put(id,Thread.currentThread());
        ApplicationBuild measured=null;
        try {
            var b=builds.findById(id).orElseThrow();
            measured=b;
            if(b.generator.endsWith("Agent Development") && workflowId==null)
                throw new IllegalArgumentException("Agent development requires a linked workflow.");
            if(!b.active()) return;
            var input=mapper.createObjectNode().put("name",attempt.name()).put("key",project.toString()).put("prompt",b.prompt);
            if (b.restoredFrom==null && !b.generator.endsWith("Agent Development"))
                input.put("policy",attempt.policy().name());
            input.put("browser",env.getProperty("SOLARAITH_BROWSER_TESTS",Boolean.class,false));
            if(b.parentId!=null) {
                var parent=release(project,b.parentId);
                var base=b.restoredFrom==null?parent:release(project,b.restoredFrom);
                input.set("previous",parse(base.specification));
                input.set("base",parse(base.files));
                input.set("current",parse(parent.files));
                input.put("restore",b.restoredFrom!=null);
            }
            StudioCompiler.Result result;
            if(b.restoredFrom!=null && input.path("previous").path("agentSource").asBoolean()) {
                if(workflowId!=null) throw new IllegalArgumentException("Restore an agent version using its explicit mode.");
                var original=release(project,b.restoredFrom);
                stage(b,"Restore",null);
                var files=input.get("base");
                if(!Arrays.equals(original.archive,StudioCompiler.archive(files)))
                    throw new IllegalArgumentException("Stored release archive does not match its source.");
                result=new StudioCompiler.Result(input.get("previous"),changes(files,input.path("current")),files,
                        WebsitePreview.read(mapper,original.preview),original.archive);
                stage(b,"Restore","Restored the selected validated release without inference.");
            } else if(workflowId!=null) {
                input.put("agentSource",b.generator.endsWith("Agent Development"));
                input.put("resumeFrontend",b.generator.endsWith("Agent Development") && workflow.planningCompleted(workflowId));
                result=workflowExecution.execute(user,project,workflowId,b,input,
                        spec->plan(b,spec),(step,log)->stage(b,step,log));
            } else {
                stage(b,"Requirements",null);
                stage(b,"Requirements",b.parentId==null?"Checked product description":"Loaded the selected source and application specification");
                int repairs=Math.clamp(env.getProperty("SOLARAITH_REPAIRS",Integer.class,0),0,3);
                while(true) {
                    try {
                        if(b.generator.startsWith("AI")) propose(b,input);
                        result=compiler.compile(input,(step,log)->stage(b,step,log));
                        break;
                    } catch(IllegalArgumentException invalid) {
                        if(!b.generator.startsWith("AI") || b.attempts>=b.allowance || b.attempts>repairs ||
                                !invalid.getMessage().startsWith("Invalid spec") && !invalid.getMessage().startsWith("Invalid structured")) throw invalid;
                        var stages=(ArrayNode)parse(b.stages);
                        ((ObjectNode)stages.get(stages.size()-1)).put("status","FAILED").put("end",System.currentTimeMillis()).put("log","Invalid specification. Retrying within budget.");
                        b.stages=stages.toString();
                    }
                }
            }
            var ready=result;
            tx.executeWithoutResult(status->{
                if(workflowId!=null) workflow.lockForUpdate(workflowId);
                var stored=workflowId==null?builds.findById(id).orElseThrow():
                        builds.lockForCancellation(project,id).orElseThrow();
                if(!stored.active()) return;
                if(workflowId!=null) workflow.finish(workflowId);
                stored.number=b.parentId==null?1:release(project,b.parentId).number+1;
                stored.finished=Instant.now();
                stored.files=ready.files().toString(); stored.specification=ready.spec().toString();
                stored.changed=ready.changed().toString(); stored.preview=ready.preview().serialize(mapper);
                stored.archive=ready.zip(); stored.status="COMPLETED";
                stored.summary=(b.parentId==null?"Initial build":b.restoredFrom==null?"Updated application":b.prompt)
                    +" · "+ready.changed().size()+" changed files";
                stored.project.setStatus(ProjectStatus.COMPLETED);
            });
        } catch(AiService.GenerationFailure e) {
            fail(id,"BLOCKED",e.getMessage(),measured);
        } catch(AiService.GenerationTimeout e) {
            fail(id,"BLOCKED","AI request timed out.",measured);
        } catch(IllegalArgumentException e) {
            fail(id,"FAILED",WorkflowArtifactCheckpoint.sanitizeReason(e.getMessage()),measured);
        } catch(IllegalStateException e) {
            String reason=Objects.toString(e.getMessage(),"");
            fail(id,"FAILED",reason.startsWith("Artifact frontend/") || reason.startsWith("Website ")
                    ?WorkflowArtifactCheckpoint.sanitizeReason(reason):"Stage failed. Check the provider and trusted build tooling.",measured);
        } catch(Exception e) {
            Thread.interrupted();
            fail(id,"FAILED","Build interrupted or unavailable. Check Node, application tooling and server configuration.",measured);
        } finally {
            workers.remove(id);
            Thread.interrupted();
        }
    }

    static ArrayNode changes(JsonNode files,JsonNode previous) {
        var changed=JsonNodeFactory.instance.arrayNode();
        var names=new TreeSet<String>();
        files.fieldNames().forEachRemaining(names::add);
        previous.fieldNames().forEachRemaining(names::add);
        names.stream().filter(name->!files.path(name).equals(previous.path(name))).forEach(changed::add);
        return changed;
    }

    private JsonNode plan(ApplicationBuild b,ObjectNode input) {
        int repairs=Math.clamp(env.getProperty("SOLARAITH_REPAIRS",Integer.class,0),0,3);
        while(true) {
            try {
                if(b.generator.startsWith("AI")) propose(b,input,false);
                return compiler.plan(input);
            } catch(InterruptedException cancelled) {
                Thread.currentThread().interrupt();
                throw new CancellationException();
            } catch(java.io.IOException unavailable) {
                throw new IllegalStateException("Application specification planning failed.",unavailable);
            } catch(IllegalArgumentException invalid) {
                if(!b.generator.startsWith("AI") || b.attempts>=b.allowance || b.attempts>repairs
                        || !invalid.getMessage().startsWith("Invalid spec")
                        && !invalid.getMessage().startsWith("Invalid structured")) throw invalid;
            }
        }
    }

    private void propose(ApplicationBuild b,ObjectNode input) {
        propose(b,input,true);
    }

    private void propose(ApplicationBuild b,ObjectNode input,boolean recordProgress) {
        if(b.attempts>=b.allowance) throw RemoteGenerationLimits.rejection("BUDGET","No AI requests remaining.");
        var options=ai.inference(GenerationCapability.WEBSITE,true);
        if(!options.provider().equals("ollama") && !limits.geminiFreeTier())
            throw RemoteGenerationLimits.rejection("CONFIGURATION","Only local models and approved free Gemini workflows are supported.");
        if(!options.provider().equals("ollama")) limits.authorize();
        String prompt="""
            Map the requested product change to additive capabilities. Return JSON only, no code or instructions.
            add is a list drawn from catalog, cart, wishlist, loans, reservations, bookings, ledger, budget, board,
            profile, contact, menu, events, orders, dashboard. For all other entities supply collections of editable records
            with name and a fields array of short field labels. Theme is blue, navy (dark), green, plum, clay or keep.
            Navigation is sidebar, top, mobile or keep. Keep existing features. Never include secrets or platform metadata.
            """+"Current: "+input.path("previous")+"\nRequest: "+b.prompt+(b.attempts>0?"\nRepair the invalid JSON specification. Use only the specified schema.":"");
        Map<String,Object> string=Map.of("type","string");
        Map<String,Object> strings=Map.of("type","array","items",string);
        var collection=Map.of("type","object","additionalProperties",false,"properties",Map.of("name",string,"fields",strings),"required",List.of("name","fields"));
        Map<String,Object> schema=Map.of("type","object","additionalProperties",false,
            "required",List.of("add","collections","navigation","theme"),"properties",Map.of(
                "add",strings,"collections",Map.of("type","array","items",collection),"navigation",string,"theme",string));
        b.attempts++;
        if(recordProgress) stage(b,b.attempts==1?"AI planning":"AI repair",null);
        else saveProgress(b);
        var answer=ai.generateArtifact(prompt,schema,"studio/spec.json",GenerationCapability.WEBSITE);
        b.tokens+=Objects.requireNonNullElse(answer.promptTokens(),0)+Objects.requireNonNullElse(answer.completionTokens(),0);
        if(answer.content()==null || answer.content().isBlank()) throw new IllegalArgumentException("Invalid structured response.");
        guard.safe(answer.content());
        var proposal=parse(answer.content());
        if(proposal==null || !proposal.isObject()) throw new IllegalArgumentException("Invalid structured response.");
        input.set("proposal",proposal);
        input.put("planner",answer.inference()==null?options.provider():answer.inference().provider());
        if(recordProgress) stage(b,"AI planning","Received structured proposal · "+b.tokens+" reported tokens");
        else saveProgress(b);
    }

    private void saveProgress(ApplicationBuild b) {
        b.revision=builds.saveAndFlush(b).revision;
    }
}
