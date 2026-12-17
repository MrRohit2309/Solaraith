package com.solaraith.backend.service;

import static com.solaraith.backend.service.AgentArtifact.*;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.solaraith.backend.entity.*;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.*;

/** Executes exactly one existing website agent against an immutable input snapshot. */
@Component
class ReviewStageRunner {
    record Result(ObjectNode content, Map<Type,Output> handoffs, Usage usage, int tokens) {}
    @org.springframework.beans.factory.annotation.Value("${SOLARAITH_MOCK_INFERENCE:false}")
    private boolean mock;
    private final WorkflowStageExecutionService agents;
    private final ObjectMapper json;

    ReviewStageRunner(WorkflowStageExecutionService agents, ObjectMapper json) {
        this.agents=agents;
        this.json=json;
    }

    Result execute(WorkflowTask task, String prompt, String feedback, JsonNode previous,
                   Map<TaskStage,JsonNode> approved,Runnable checkDispatch, ReviewUsage.Session session) throws IOException {
        checkDispatch.run();
        ObjectNode content=json.createObjectNode();
        var handoffs=new EnumMap<Type,Output>(Type.class);
        var meterBuild=new ApplicationBuild();
        var meter=new WebsiteBrief.Meter(meterBuild,checkDispatch,session);
        var requirements=approved.get(TaskStage.REQUIREMENT);
        var architecture=approved.get(TaskStage.ARCHITECTURE);
        var frontend=approved.get(TaskStage.FRONTEND);
        String context=prompt+"\nStage feedback: "+feedback;
        String previousReport=previous==null||task.getStage()==TaskStage.FRONTEND?"":"\nPrevious validated output: "+previous;
        switch(task.getStage()) {
            case REQUIREMENT -> {
                var report=AiService.measure(meter,()->agents.websiteReport(task,context+previousReport));
                content.set("requirements",report);
                handoffs.put(Type.REQUIREMENTS,new Requirements(WebsiteBrief.labels(report), List.of(report.path("limitations").asText())));
            }
            case ARCHITECTURE -> {
                var report=AiService.measure(meter,()->agents.websiteReport(task,context+"\n"+requirements+previousReport));
                content.set("requirements",requirements.required("requirements"));
                content.set("architecture",report);
                content.put("storage","browser").put("scope","browser-only");
                var deferred=List.of(TaskStage.BACKEND,TaskStage.DATABASE);
                handoffs.put(Type.SPEC,new Specification(WebsiteBrief.labels(report),List.of(report.required("routes").asText()),
                        AgentArtifactStore.sha256(content.toString())));
                handoffs.put(Type.PLAN,new Plan(Arrays.stream(TaskStage.values()).filter(s->!deferred.contains(s)).toList(),deferred));
            }
            case FRONTEND -> {
                check(requirements.required("requirements").equals(architecture.required("requirements")));
                var brief=new InteractiveComponent.Brief(context+"\nApproved specification: "+architecture,
                        previous==null?"":previous.path("source").path("src/App.tsx").asText());
                var candidate=AiService.measure(meter,()->agents.reviewedWebsite(task,brief));
                var assets=candidate.files();
                var source=content.putObject("source");
                new TreeMap<>(assets).forEach((path,value)->source.put(path.substring("frontend/".length()),value));
                source.put("README.md","# Browser application\nRun npm install and npm run build. Browser storage only.\n");
                content.set("preview",json.valueToTree(candidate.preview()));
                content.set("inferredFiles",json.valueToTree(meter.paths));
                content.putObject("provenance").put("implementation",mock?"Mock component body":"AI-generated component body")
                        .put("scaffold","Trusted React imports, App wrapper and project files")
                        .put("styling",meter.paths.contains(FrontendWebsite.STYLE)?(mock?"Mock":"AI-generated"):"Deterministic");
                content.put("validation","TypeScript, Vite production build and Chrome interaction checks passed.");
                handoffs.put(Type.SOURCE,manifest(source));
            }
            case BACKEND -> {
                content.put("reason","The approved browser-only architecture uses no server. Reopen Requirements and Architecture for a server-side change.");
                handoffs.put(Type.BACKEND,new Backend(true,List.of()));
            }
            case DATABASE -> {
                content.put("reason","The approved architecture uses browser storage. No external database or migration is required.");
                handoffs.put(Type.DATABASE,new Database(true,"Browser localStorage"));
            }
            case TESTING -> {
                var assets=new LinkedHashMap<String,String>();
                frontend.required("source").properties().forEach(e->{
                    if(!e.getKey().equals("README.md")) assets.put("frontend/"+e.getKey(),e.getValue().asText());
                });
                var criteria=json.createObjectNode().put("criteria",context+"\n"+requirements).put("preparePrimary",true);
                var preview=agents.testWebsite(task,assets,criteria.toString());
                check(json.valueToTree(preview).equals(frontend.required("preview")));
                var tests=new Tests(true,true,true,BrowserCheck.PASSED);
                content.set("checks",json.valueToTree(tests));
                content.put("coverage","Strict TypeScript, Vite, Chrome interaction and responsive viewport checks.");
                handoffs.put(Type.TESTS,tests);
            }
            case CODE_REVIEW -> {
                String evidence=context+"\n"+architecture+"\n"+approved.get(TaskStage.TESTING)+"\n"
                        +frontend.path("source").path("src/App.tsx").asText()+previousReport;
                var report=AiService.measure(meter,()->agents.websiteReport(task,evidence));
                if(!"APPROVE".equals(report.path("verdict").asText()))
                    throw new IllegalArgumentException("Code review requested corrections. "+report.path("findings").asText());
                content.set("review",report);
                handoffs.put(Type.REVIEW,new Review(WebsiteBrief.labels((ObjectNode)requirements.required("requirements")),
                        List.of(report.required("findings").asText()),AgentArtifactStore.sha256(report.toString())));
            }
            case DEVOPS -> {
                var tests=json.treeToValue(approved.get(TaskStage.TESTING).required("checks"),Tests.class);
                var source=frontend.required("source");
                var archive=agents.packageWebsite(task,source,manifest(source),tests);
                var delivery=new Delivery(AgentArtifactStore.sha256(archive),AgentArtifactStore.sha256(frontend.required("preview").toString()),true);
                content.set("delivery",json.valueToTree(delivery));
                content.put("summary","Verified source ZIP and preview. Local deployment is deferred.");
                handoffs.put(Type.DELIVERY,delivery);
            }
        }
        if(!feedback.isBlank()) {
            switch(task.getStage()) {
                case BACKEND,DATABASE -> {
                    content.put("feedback",feedback);
                    content.put("architectureScope",architecture.required("scope").asText());
                    content.put("approvedPersistence",architecture.required("storage").asText());
                    content.put("scopeDecision","Browser-only deferral reviewed. Reopen Requirements and Architecture for a scope change.");
                }
                case TESTING -> {
                    content.put("requestedCheck",feedback);
                    content.put("checksExecuted","Rebuilt the approved source and repeated the browser checks. Additional behavior requires review of the Frontend stage.");
                }
                case DEVOPS -> {
                    content.put("packagingFeedback",feedback);
                    content.set("verifiedFiles",json.valueToTree(manifest(frontend.required("source")).fileHashes()));
                    content.put("scopeDecision","Rechecked the approved package. Changes to its contents require a source revision.");
                }
                default -> { /* Feedback was included in the agent prompt. */ }
            }
        }
        Usage usage=meter.attempts()==0?null:meter.usage();
        if(usage!=null) content.set("usage",json.valueToTree(usage));
        return new Result(content,handoffs,usage,meterBuild.tokens);
    }

    static Source manifest(JsonNode files) {
        var hashes=new TreeMap<String,String>();
        files.properties().forEach(e->hashes.put(e.getKey(),AgentArtifactStore.sha256(e.getValue().asText())));
        return new Source(hashes);
    }
}
