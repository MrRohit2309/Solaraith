package com.solaraith.backend.service;

import static com.solaraith.backend.service.AgentArtifact.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.solaraith.backend.entity.*;
import org.springframework.stereotype.Service;
import java.time.Instant;
import java.util.*;
import java.util.function.BiConsumer;
import java.util.function.Function;

@Service
class StudioWorkflowExecutionService {
    private final StudioWorkflowService workflow;
    private final WorkflowStageExecutionService agents;
    private final AgentArtifactStore artifacts;
    private final StudioCompiler compiler;
    private final ObjectMapper json;

    StudioWorkflowExecutionService(StudioWorkflowService workflow, WorkflowStageExecutionService agents, AgentArtifactStore artifacts,
            StudioCompiler compiler, ObjectMapper json) {
        this.workflow=workflow;
        this.agents=agents;
        this.artifacts=artifacts;
        this.compiler=compiler;
        this.json=json;
    }

    StudioCompiler.Result execute(UUID owner, UUID project, UUID workflowId, ApplicationBuild build,
            ObjectNode input, Function<ObjectNode,JsonNode> planner, BiConsumer<String,String> progress)
            throws java.io.IOException, InterruptedException {
        if (build.generator != null && build.generator.startsWith("Interactive"))
            throw new IllegalStateException("Interactive builds execute one approved dispatch at a time.");
        var scope=new AgentArtifactStore.Scope(owner,project,build.id,workflowId);
        var context=context(input);

        boolean website=input.path("agentSource").asBoolean();
        Instant began;
        JsonNode spec;
        List<String> criteria,limitations;
        Ref requirement,specification,plan;
        if(input.path("resumeFrontend").asBoolean()) {
            var restored=restorePlanning(scope,input.path("prompt").asText(),build);
            requirement=restored.requirement();
            specification=restored.specification();
            plan=restored.plan();
            spec=restored.spec();
            criteria=restored.criteria();
            limitations=restored.limitations();
        } else {
        var requirementTask=start(workflowId,TaskStage.REQUIREMENT,progress);
        var reqMeter=new WebsiteBrief.Meter(build);
        began=Instant.now();

        if(website) {
            var analysis=AiService.measure(reqMeter,()->agents.websiteReport(requirementTask,context));
            var model=json.createObjectNode().put("agentSource",true).put("mock",build.generator.startsWith("Mock")).put("purpose",analysis.path("purpose").asText());
            model.set("requirements",analysis);
            model.set("criteria",json.valueToTree(WebsiteBrief.labels(analysis)));
            model.putArray("limitations").add("Browser only. No generated server, database or cloud deployment.")
                    .add(analysis.path("limitations").asText());
            model.putArray("collections");
            spec=model;
        } else {
            agentReport(workflowId,TaskStage.REQUIREMENT,context,null,progress);
            spec=planner.apply(input);
        }
        criteria=strings(spec.path("criteria"));
        limitations=strings(spec.path("limitations"));
        requirement=record(scope,requirementTask,Type.REQUIREMENTS,List.of(),
                new Requirements(criteria,limitations),began,website?reqMeter:null);
        finish(workflowId,TaskStage.REQUIREMENT,TaskStatus.COMPLETED,progress,website?
                reqMeter.summary()+" · Request → requirements.json · "+spec.path("requirements").path("acceptance").asText():
                "Requirement agent completed · "+criteria.size()+" supported criteria normalized.");

        var architectureTask=start(workflowId,TaskStage.ARCHITECTURE,progress);
        began=Instant.now();
        var archMeter=new WebsiteBrief.Meter(build);
        if(website) {
            var upstream=artifacts.read(scope,requirement).output();
            var design=AiService.measure(archMeter,()->agents.websiteReport(architectureTask,context+"\n"+upstream));
            var model=(ObjectNode)spec;
            model.set("architecture",design);
            model.set("modules",json.valueToTree(WebsiteBrief.labels(design)));
            model.putArray("routes").add(design.path("routes").asText());
        } else agentReport(workflowId,TaskStage.ARCHITECTURE,context,null,progress);
        // Review and file provenance are release metadata added after this design is frozen.
        String specHash=AgentArtifactStore.sha256(encode(website?spec.path("architecture"):spec));
        specification=record(scope,architectureTask,Type.SPEC,List.of(requirement),
                new Specification(strings(spec.path("modules")),strings(spec.path("routes")),specHash),began,website?archMeter:null);
        plan=append(scope,architectureTask,Type.PLAN,List.of(specification),
                new Plan(List.of(TaskStage.REQUIREMENT,TaskStage.ARCHITECTURE,TaskStage.FRONTEND,
                        TaskStage.TESTING,TaskStage.CODE_REVIEW,TaskStage.DEVOPS),
                        List.of(TaskStage.BACKEND,TaskStage.DATABASE)));
        finish(workflowId,TaskStage.ARCHITECTURE,TaskStatus.COMPLETED,progress,website?
                archMeter.summary()+" · Requirements → application-spec.json + execution-plan.json · "+spec.path("architecture").path("plan").asText():
                "Architecture agent completed · validated specification and execution plan recorded.");

        }
        var frontendTask=start(workflowId,TaskStage.FRONTEND,progress);
        began=Instant.now();
        var frontendMeter=new WebsiteBrief.Meter(build);
        StudioCompiler.Result compiled=null;
        Map<String,String> assets=Map.of();
        JsonNode files;
        if(website) {
            String brief=implementationBrief(scope,input,requirement,specification,plan);
            assets=AiService.measure(frontendMeter,()->agents.websiteSource(frontendTask,brief));
            var entries=json.createObjectNode();
            new TreeMap<>(assets).forEach((path,text)->entries.put(path.substring("frontend/".length()),text));
            entries.put("README.md","# Browser application\n\nRun npm install, then npm run dev. Verify with npm run build.\n"
                    +"Local browser data only. No server or deployment is included.\n");
            files=entries;
            if(!assets.containsKey(FrontendWebsite.APP)
                    || (!input.path("resumeFrontend").asBoolean() && !frontendMeter.paths.contains(FrontendWebsite.APP)))
                throw new IllegalArgumentException("No generated App.tsx.");
            var inferred=new LinkedHashSet<String>(frontendMeter.paths);
            inferred.add(FrontendWebsite.APP);
            ((ObjectNode)spec).set("inferredFiles",json.valueToTree(inferred));
        } else {
            agentReport(workflowId,TaskStage.FRONTEND,context,null,progress);
            compiled=compiler.compile(input,progress);
            if(!spec.equals(compiled.spec()))
                throw new IllegalStateException("Compiled output does not match the validated application specification.");
            files=compiled.files();
        }
        var sourceHashes=new LinkedHashMap<String,String>();
        files.fields().forEachRemaining(field->
                sourceHashes.put(field.getKey(),AgentArtifactStore.sha256(field.getValue().asText())));
        var source=website && frontendMeter.attempts()==0 && input.path("resumeFrontend").asBoolean()
                ? artifacts.append(scope,frontendTask.getId(),new Entry(Type.SOURCE,List.of(specification,plan),
                        new Source(sourceHashes),Method.RESTORED,Validation.PASSED,began,Instant.now(),null,null))
                : record(scope,frontendTask,Type.SOURCE,List.of(specification,plan),new Source(sourceHashes),began,
                        website?frontendMeter:null);
        finish(workflowId,TaskStage.FRONTEND,TaskStatus.COMPLETED,progress,website?
                (frontendMeter.attempts()>0?frontendMeter.summary()+" · ":"Resumed AI checkpoint · ")
                        +"Requirements + architecture → "+spec.path("inferredFiles")
                        +" · remaining files deterministic · App SHA-256 "+sourceHashes.get("src/App.tsx"):
                "Frontend agent completed · "+sourceHashes.size()+" source files compiled and validated.");

        var backendTask=defer(workflowId,TaskStage.BACKEND,progress,
                "Browser-only Studio output runs in the browser; no backend services are generated.");
        var backend=append(scope,backendTask,Type.BACKEND,List.of(plan,source),
                new Backend(true,List.of()),Validation.DEFERRED,Diagnostic.BROWSER_ONLY);

        var databaseTask=defer(workflowId,TaskStage.DATABASE,progress,
                "Browser-local persistence is used; no application database is generated.");
        var database=append(scope,databaseTask,Type.DATABASE,List.of(plan,backend),
                new Database(true,"Browser-local localStorage/v1; no application database is generated."),
                Validation.DEFERRED,Diagnostic.BROWSER_ONLY);

        var testingTask=start(workflowId,TaskStage.TESTING,progress);
        began=Instant.now();
        WebsitePreview tested=null;
        if(website) {
            var accepted=(Requirements)artifacts.read(scope,requirement).output();
            var acceptance=json.createArrayNode().add(input.path("prompt").asText());
            accepted.criteria().forEach(acceptance::add);
            tested=agents.testWebsite(testingTask,assets,encode(acceptance));
        } else agentReport(workflowId,TaskStage.TESTING,context,null,progress);
        boolean browser=website || input.path("browser").asBoolean(false);
        var tests=record(scope,testingTask,Type.TESTS,List.of(source,backend,database),
                new Tests(true,true,true,browser?BrowserCheck.PASSED:BrowserCheck.DISABLED),began,null);
        finish(workflowId,TaskStage.TESTING,TaskStatus.COMPLETED,progress,website?
                "Source + criteria → strict TypeScript, Vite, Chrome interaction and three viewport checks passed.":
                "Studio typecheck, production bundle, and generated regression tests passed"
                        +(browser?"; Chrome checks passed.":"; Chrome checks disabled."));

        var reviewTask=start(workflowId,TaskStage.CODE_REVIEW,progress);
        began=Instant.now();
        var reviewMeter=new WebsiteBrief.Meter(build);
        String reviewReport;
        if(website) {
            String evidence=context+"\n"+artifacts.read(scope,requirement).output()+"\n"
                    +artifacts.read(scope,specification).output()+"\n"+artifacts.read(scope,tests).output()
                    +"\nBrowser smoke checks cover an interaction and widths 1440, 768, 390. Audit other requirements against source."
                    +reviewSource(files);
            var findings=AiService.measure(reviewMeter,()->agents.websiteReport(reviewTask,evidence));
            reviewReport=encode(findings);
            if(!"APPROVE".equals(findings.path("verdict").asText()))
                throw new IllegalArgumentException("Code review blocked publication. "+findings.path("findings").asText());
            ((ObjectNode)spec).set("review",findings);
        } else reviewReport=agentReport(workflowId,TaskStage.CODE_REVIEW,context,reviewSource(files),progress);
        var review=record(scope,reviewTask,Type.REVIEW,List.of(requirement,specification,source,tests),
                new Review(criteria,limitations,AgentArtifactStore.sha256(reviewReport)),began,website?reviewMeter:null);
        finish(workflowId,TaskStage.CODE_REVIEW,TaskStatus.COMPLETED,progress,website?
                reviewMeter.summary()+" · Source + requirements + tests → "+spec.path("review").path("findings").asText():
                "Code review report recorded; platform limitations remain documented.");

        var deliveryTask=start(workflowId,TaskStage.DEVOPS,progress);
        StudioCompiler.Result result;
        if(website) {
            var design=(Specification)artifacts.read(scope,specification).output();
            check(design.specificationHash().equals(AgentArtifactStore.sha256(encode(spec.path("architecture")))));
            var manifest=(Source)artifacts.read(scope,source).output();
            var checks=(Tests)artifacts.read(scope,tests).output();
            var approved=(Review)artifacts.read(scope,review).output();
            check(approved.reportSha256().equals(AgentArtifactStore.sha256(encode(spec.path("review")))));
            byte[] archive=agents.packageWebsite(deliveryTask,files,manifest,checks);
            result=new StudioCompiler.Result(spec,StudioService.changes(files,input.path("current")),files,tested,archive);
        } else {
            agentReport(workflowId,TaskStage.DEVOPS,context,null,progress);
            result=compiled;
        }
        String preview=result.preview().serialize(json);
        append(scope,deliveryTask,Type.DELIVERY,List.of(source,tests,review),
                new Delivery(AgentArtifactStore.sha256(result.zip()),AgentArtifactStore.sha256(preview),true),
                Validation.PASSED,Diagnostic.DEPLOYMENT_DEFERRED);
        progress.accept(stageName(TaskStage.DEVOPS),
                "Verified preview and ZIP prepared · cloud deployment deferred.");
        return result;
    }

    // Auxiliary reports can use a different provider from the structured planner.
    // Observe them separately without charging them to the planner's repair allowance.
    private String agentReport(UUID workflowId, TaskStage stage, String context, String source,
                               BiConsumer<String,String> progress) {
        var meter = new WebsiteBrief.Meter(new ApplicationBuild());
        String report = AiService.measure(meter, () -> agents.executeStudioAgent(workflowId,stage,context,source));
        if (meter.attempts() > 0) progress.accept(stageName(stage)+" report",meter.summary());
        return report;
    }

    private String implementationBrief(AgentArtifactStore.Scope scope,ObjectNode input,Ref requirements,Ref spec,Ref plan) {
        var request=(Requirements)artifacts.read(scope,requirements).output();
        var design=(Specification)artifacts.read(scope,spec).output();
        var execution=(Plan)artifacts.read(scope,plan).output();
        check(execution.required().contains(TaskStage.FRONTEND));
        return "Product: "+input.path("name").asText()+"\nRequest: "+input.path("prompt").asText()
                +"\nAcceptance: "+request.criteria()+"\nDesign: "+design.modules()
                +"\nMark the initial clickable control from clickInteraction with data-testid=\"primary-action\"."
                +" Clicking must visibly change rendered text. Use accessible labels. Set brand colors once."
                +" For search, use an initially visible input type=search that updates visible results as the user types."
                +(input.has("base")?"\nModify this previous App.tsx, preserving unrelated behavior and storage keys:\n"
                    +input.path("base").path("src/App.tsx").asText():"");
    }

    void verifyFrontendRecovery(UUID owner,UUID project,ApplicationBuild build) {
        if(build.getWorkflowRun()==null) throw new IllegalArgumentException("Studio workflow is unavailable.");
        var scope=new AgentArtifactStore.Scope(owner,project,build.id,build.getWorkflowRun().getId());
        restorePlanning(scope,Objects.requireNonNullElse(build.prompt,""),build);
    }

    private record RestoredPlanning(ObjectNode spec,List<String> criteria,List<String> limitations,
            Ref requirement,Ref specification,Ref plan) {}

    private RestoredPlanning restorePlanning(AgentArtifactStore.Scope scope,String prompt,ApplicationBuild build) {
        var existing=artifacts.existingTypes(scope);
        check(existing.equals(Set.of(Type.REQUIREMENTS,Type.SPEC,Type.PLAN)));
        var requirement=artifacts.find(scope,Type.REQUIREMENTS);
        var specification=artifacts.find(scope,Type.SPEC);
        var plan=artifacts.find(scope,Type.PLAN);
        var reqEntry=artifacts.read(scope,requirement);
        var specEntry=artifacts.read(scope,specification);
        var planEntry=artifacts.read(scope,plan);
        check(reqEntry.validation()==Validation.PASSED
                && specEntry.validation()==Validation.PASSED
                && planEntry.validation()==Validation.PASSED);
        var req=(Requirements)reqEntry.output();
        var design=(Specification)specEntry.output();
        var execution=(Plan)planEntry.output();
        check(execution.required().contains(TaskStage.FRONTEND)
                && execution.deferred().containsAll(List.of(TaskStage.BACKEND,TaskStage.DATABASE)));
        var restored=json.createObjectNode().put("agentSource",true)
                .put("mock",build.generator!=null && build.generator.startsWith("Mock"))
                .put("purpose",prompt);
        restored.set("criteria",json.valueToTree(req.criteria()));
        restored.set("limitations",json.valueToTree(req.unsupported()));
        restored.set("modules",json.valueToTree(design.modules()));
        restored.set("routes",json.valueToTree(design.routes()));
        restored.putArray("collections");
        var architecture=restored.putObject("architecture");
        for(String label:design.modules()) {
            int separator=label.indexOf(": ");
            check(separator>0);
            architecture.put(label.substring(0,separator),label.substring(separator+2));
        }
        check(design.specificationHash().equals(AgentArtifactStore.sha256(encode(architecture))));
        return new RestoredPlanning(restored,req.criteria(),req.unsupported(),requirement,specification,plan);
    }

    private Ref record(AgentArtifactStore.Scope scope,WorkflowTask task,Type type,List<Ref> inputs,Output output,
            Instant started,WebsiteBrief.Meter meter) {
        return artifacts.append(scope,task.getId(),new Entry(type,inputs,output,
                meter==null?Method.DETERMINISTIC:Method.AI_ASSISTED,Validation.PASSED,
                started,Instant.now(),null,meter==null?null:meter.usage()));
    }

    private WorkflowTask start(UUID workflowId, TaskStage stage,
            BiConsumer<String,String> progress) {
        var task=workflow.start(workflowId,stage);
        progress.accept(stageName(stage),null);
        return task;
    }

    private WorkflowTask defer(UUID workflowId, TaskStage stage,
            BiConsumer<String,String> progress, String reason) {
        var task=workflow.defer(workflowId,stage);
        progress.accept(stageName(stage),reason);
        return task;
    }

    private void finish(UUID workflowId, TaskStage stage,
            TaskStatus outcome, BiConsumer<String,String> progress, String message) {
        workflow.finishStage(workflowId,stage,outcome);
        progress.accept(stageName(stage),message);
    }

    private Ref append(AgentArtifactStore.Scope scope, WorkflowTask task, Type type,
            List<Ref> inputs, Output output) {
        return append(scope,task,type,inputs,output,Validation.PASSED,null);
    }

    private Ref append(AgentArtifactStore.Scope scope, WorkflowTask task, Type type,
            List<Ref> inputs, Output output, Validation validation, Diagnostic diagnostic) {
        Instant started=Instant.now();
        return artifacts.append(scope,task.getId(),new Entry(type,inputs,output,Method.DETERMINISTIC,
                validation,started,Instant.now(),diagnostic,null));
    }

    private String context(ObjectNode input) {
        var existing=input.get("previous");
        return "Studio product request:\n"+input.path("prompt").asText()
                +(existing==null?"":"\n\nCurrent validated application specification:\n"+existing);
    }

    private String reviewSource(JsonNode files) {
        var selected=List.of("src/App.tsx","src/logic.ts","src/storage.ts","src/Records.tsx","test.mjs");
        var source=new StringBuilder();
        for(String path:selected) {
            JsonNode content=files.get(path);
            if(content!=null) source.append("\n--- ").append(path).append(" ---\n").append(content.asText()).append('\n');
        }
        return source.toString();
    }

    private List<String> strings(JsonNode array) {
        if(!array.isArray()) throw new IllegalArgumentException("Invalid specification: expected a validated list.");
        var values=new ArrayList<String>();
        array.forEach(value->values.add(value.asText()));
        return List.copyOf(values);
    }

    private String encode(JsonNode value) {
        try {return json.writeValueAsString(value);}
        catch(JsonProcessingException invalid) {throw new IllegalArgumentException("Invalid specification.");}
    }

    private String stageName(TaskStage stage) {
        return switch(stage) {
            case REQUIREMENT -> "Requirements";
            case ARCHITECTURE -> "Architecture";
            case FRONTEND -> "Frontend";
            case BACKEND -> "Backend";
            case DATABASE -> "Database";
            case TESTING -> "Testing";
            case CODE_REVIEW -> "Code review";
            case DEVOPS -> "Delivery";
        };
    }
}
