package com.solaraith.backend.service;

import static com.solaraith.backend.service.AgentArtifact.*;
import static com.solaraith.backend.service.AgentArtifactStore.sha256;
import static com.solaraith.backend.entity.TaskStage.*;
import com.fasterxml.jackson.databind.*;
import com.solaraith.backend.entity.TaskStage;
import org.springframework.stereotype.Component;
import java.io.IOException;
import java.util.*;

/** Deterministic handlers for the existing review jobs. No inference dependency. */
@Component
class NativeReviewStages {
    private final StudioCompiler compiler;
    private final ObjectMapper json;

    NativeReviewStages(StudioCompiler compiler, ObjectMapper json) {
        this.compiler=compiler;
        this.json=json;
    }

    ReviewStageRunner.Result execute(StageReviewService.Work w, Runnable check)
            throws IOException, InterruptedException {
        check.run();
        var out=json.createObjectNode().put("generation","Native · deterministic");
        var artifacts=new EnumMap<Type,Output>(Type.class);
        var revision=w.revision();
        var key=w.scope().project().toString();
        var design=w.approved().get(ARCHITECTURE);
        var frontend=w.approved().get(FRONTEND);
        switch(revision.stage()) {
            case REQUIREMENT -> {
                var input=json.createObjectNode().put("reviewStage","REQUIREMENT").put("key",key)
                        .put("name",w.task().getWorkflowRun().getProject().getName())
                        .put("prompt",w.prompt()).put("feedback",revision.feedback());
                if(w.previous()!=null) input.set("previous",w.previous().required("requirements"));
                var requirements=compiler.plan(input);
                out.set("requirements",requirements);
                var labels=new ArrayList<String>();
                requirements.required("functions").forEach(f->labels.add(f.required("label").asText()));
                var gaps=new ArrayList<String>();
                requirements.required("unsupported").forEach(g->gaps.add(g.asText()));
                requirements.required("ambiguous").forEach(g->gaps.add(g.asText()));
                if(labels.isEmpty()) labels.add("Clarify the requested record editor.");
                if(requirements.path("version").asInt()==2)
                    labels.add("registry-sha256="+sha256(requirements.toString()));
                artifacts.put(Type.REQUIREMENTS,new Requirements(labels,gaps));
            }
            case ARCHITECTURE -> {
                var ref=revision.inputs().required(0);
                var input=json.createObjectNode().put("reviewStage","ARCHITECTURE").put("feedback",revision.feedback());
                input.set("approved",w.approved().get(REQUIREMENT).required("requirements"));
                if(w.previous()!=null && ref.equals(w.previous().path("requirementRef")))
                    input.set("previous",w.previous().required("specification"));
                var planned=compiler.plan(input);
                if(planned.has("issues")) throw new IllegalArgumentException(planned.required("issues").required(0).asText());
                var spec=planned.required("specification");
                var digest=sha256(spec.toString());
                out.set("requirementRef",ref);
                out.set("capabilities",planned.required("capabilities"));
                out.set("specification",spec);
                out.put("specificationHash",digest);
                out.putArray("deferred").add("Backend").add("Database").add("Deployment");
                var routes=new ArrayList<String>();
                spec.required("sage").required("pages").forEach(p->routes.add(p.required("route").asText()));
                var capabilities=new ArrayList<String>();
                planned.required("capabilities").forEach(c->capabilities.add(c.asText()));
                artifacts.put(Type.SPEC,new Specification(capabilities,routes,digest));
                var deferred=List.of(BACKEND,DATABASE);
                artifacts.put(Type.PLAN,new Plan(Arrays.stream(TaskStage.values()).filter(s->!deferred.contains(s)).toList(),deferred));
            }
            case FRONTEND, TESTING -> {
                boolean testing=revision.stage()==TESTING;
                var spec=design.required("specification");
                var input=json.createObjectNode().put("key",key).put("browser",testing);
                input.set("approvedSpecification",spec);
                var result=compiler.compile(input,(stage,log)->check.run());
                if(!spec.equals(result.spec()) || !sha256(result.spec().toString()).equals(design.required("specificationHash").asText()))
                    throw new IllegalStateException("Compiler changed the approved specification.");
                JsonNode preview=json.valueToTree(result.preview());
                out.set("specificationHash",design.required("specificationHash"));
                if(testing) {
                    if(!result.files().equals(frontend.required("source")) || !preview.equals(frontend.required("preview")))
                        throw new IllegalStateException("Rebuilt assets differ from the reviewed application.");
                    var tests=new Tests(true,true,true,BrowserCheck.PASSED);
                    out.set("checks",json.valueToTree(tests));
                    artifacts.put(Type.TESTS,tests);
                } else {
                    out.set("architectureRef",revision.inputs().required(0));
                    out.set("preview",preview);
                    out.set("source",result.files());
                    out.put("validation","Trusted templates, TypeScript, Vite and template regression tests passed.");
                    artifacts.put(Type.SOURCE,ReviewStageRunner.manifest(result.files()));
                }
            }
            case BACKEND -> {
                out.put("reason","Backend deferred. This application runs entirely in the browser.");
                artifacts.put(Type.BACKEND,new Backend(true,List.of()));
            }
            case DATABASE -> {
                out.put("reason","Database deferred. Records use browser localStorage.");
                artifacts.put(Type.DATABASE,new Database(true,"Browser localStorage"));
            }
            case CODE_REVIEW -> {
                var spec=design.required("specification");
                var model=json.readTree(frontend.required("source").required("src/model.json").asText());
                var fields=new ArrayList<>(List.of("name","key","category","modules","collections","routes","navigation"));
                if(spec.path("sage").path("specificationVersion").asInt()==2) fields.add("sage");
                for(var field:fields) if(!spec.required(field).equals(model.required(field)))
                    throw new IllegalStateException("Generated application model changed.");
                var gaps=List.of("Browser storage only. No server, relationship enforcement or deployment.");
                var report=out.putObject("review");
                report.set("verifiedModelProperties",json.valueToTree(fields));
                report.set("limitations",json.valueToTree(gaps));
                artifacts.put(Type.REVIEW,new Review(fields,gaps,sha256(report.toString())));
            }
            case DEVOPS -> {
                var source=frontend.required("source");
                var delivery=new Delivery(sha256(StudioCompiler.archive(source)),sha256(frontend.required("preview").toString()),true);
                out.set("delivery",json.valueToTree(delivery));
                out.set("verifiedFiles",json.valueToTree(ReviewStageRunner.manifest(source).fileHashes()));
                artifacts.put(Type.DELIVERY,delivery);
            }
        }
        check.run();
        return new ReviewStageRunner.Result(out,artifacts,null,0);
    }
}
