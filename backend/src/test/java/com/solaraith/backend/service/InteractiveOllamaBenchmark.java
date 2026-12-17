package com.solaraith.backend.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.entity.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.ollama.OllamaChatModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.test.util.ReflectionTestUtils;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Explicit, single-case comparison on synthetic approved inputs. Excluded from *Test. */
class InteractiveOllamaBenchmark {
    static final Map<String,String> CASES=Map.of(
            "tasks","Title and Done checkbox. Count completed tasks.",
            "inventory","Product name and nonnegative integer Quantity. Sum all quantities.",
            "contacts","Name and valid Email. Count contacts.",
            "expenses","Description and positive Amount. Sum all amounts.",
            "library","Title and Borrowed checkbox. Count borrowed books.");
    static String brief(String scenario) {
        return "Build a responsive "+scenario+" manager with browser localStorage. Approved specification: "
                +CASES.get(scenario)+" Start empty. Require both fields (checkbox can be unchecked). "
                +"One list and one editor. Implement CRUD, validation, search by first field, and live aggregate. "
                +"Click visible Add button data-testid=primary-action to open editor and change visible text. "
                +"Use data-testid=first and second for inputs, save for submit (close on success), row for each visible record, "
                +"edit and delete on row buttons (delete immediately), total for the numeric aggregate only. "
                +"Keep input type=search visible. Show matching count even for empty search results and show query text "
                +"so searching an empty list changes visible text. Reload must restore saved data.";
    }

    // Record the last confirmed gate per attempt. Missing later stages remain unknown.
    private static void gates(com.fasterxml.jackson.databind.node.ObjectNode report, String outcome) {
        switch(outcome) {
            case "PASS","BROWSER" -> report.put("source",true).put("typescript",true).put("vite",true);
            case "BUNDLE" -> report.put("source",true).put("typescript",true).put("vite",false);
            case "TYPESCRIPT" -> report.put("source",true).put("typescript",false);
            case "VALIDATION","HTML_OR_MODULE","HTML","BOUNDARY","BARE_JSX","DEPENDENCY","INVALID_JSON","DUPLICATE_PROPERTY",
                 "MARKDOWN","HOOKS","RETURN","INCOMPLETE","COVERAGE","PERSISTENCE","TRUNCATED" -> report.put("source",false);
            default -> { /* Transport or tooling error, no validation claim. */ }
        }
        report.put("outcome",outcome);
    }

    @Test void oneAuthorizedTrial() throws Exception {
        assertEquals("YES",System.getenv("SOLARAITH_ALLOW_LOCAL_TRIAL"));
        String model=System.getProperty("trial.model"), mode=System.getProperty("trial.mode");
        String scenario=System.getProperty("trial.scenario");
        assertTrue(Set.of("llama3.2","qwen2.5-coder:3b","qwen2.5-coder:1.5b").contains(model));
        assertTrue(Set.of("full","guided").contains(mode) && CASES.containsKey(scenario));
        Path root=Path.of("").toAbsolutePath().getParent();
        Path out=Path.of(System.getProperty("trial.output")).toRealPath();
        assertTrue(out.toString().matches("/private/tmp/solaraith-trial[.][A-Za-z0-9]+"));
        var api=OllamaApi.builder().baseUrl("http://127.0.0.1:11434").build();
        var client=OllamaChatModel.builder().ollamaApi(api)
                .retryTemplate(org.springframework.retry.support.RetryTemplate.builder().maxAttempts(1).build()).build();
        var local=new OllamaGenerationProvider(ChatClient.builder(client));
        var json=new ObjectMapper();
        var report=json.createObjectNode().put("model",model).put("mode",mode).put("scenario",scenario);
        var calls=report.putArray("calls");
        var provider=new GenerationProvider() {
            public String id(){return local.id();}
            public Response generate(Request request) throws InterruptedException {
                long start=System.nanoTime();
                var call=calls.addObject().put("outputLimit",request.inference().maxOutput());
                try {
                    var response=local.generate(request);
                    call.put("prompt",response.promptTokens()).put("completion",response.completionTokens())
                            .put("termination",response.finishReason());
                    return response;
                } finally {call.put("ms",(System.nanoTime()-start)/1_000_000);}
            }
        };
        var env=new MockEnvironment().withProperty("app.generation.default.context","8192")
                .withProperty("app.generation.default.max-output","4096")
                .withProperty("app.generation.default.temperature","0.1")
                .withProperty("app.generation.default.timeout","180s");
        var checkpoints=mock(WorkflowArtifactCheckpoint.class);
        var failures=report.putArray("failures");
        doAnswer(call->{
            WorkflowArtifactCheckpoint.FailureDiagnostic d=call.getArgument(2);
            String code=d.category();
            if("VALIDATION".equals(code)) {
                if(d.reason().contains("TypeScript validation failed")) code="TYPESCRIPT";
                else if(d.reason().contains("Vite validation failed")) code="BUNDLE";
                else if(d.reason().contains("HTML document")) code="HTML_OR_MODULE";
            }
            failures.add(code);
            if(!calls.isEmpty()) gates((com.fasterxml.jackson.databind.node.ObjectNode)calls.get(calls.size()-1),code);
            return null;
        }).when(checkpoints).recordFailure(any(),any(),any());
        var ai=new AiService(provider,null,model,env);
        var service=new WorkflowArtifactService(ai,null,json,checkpoints,null);
        ReflectionTestUtils.setField(service,"websiteToolingRoot",root.toString());
        ReflectionTestUtils.setField(service,"deterministicWebsiteStyling",true);
        ReflectionTestUtils.setField(service,"interactiveStyling",true);
        var task=new WorkflowTask(new WorkflowRun(null,WorkflowMode.STUDIO),TaskStage.FRONTEND);
        String request=brief(scenario);
        long start=System.nanoTime();
        boolean built=false, passed=false;
        try {
            var files=mode.equals("full")?service.generateWebsiteBundle(task,request,root,null)
                    :service.reviewedComponent(task,new InteractiveComponent.Brief(request,"")).files();
            built=true;
            gates((com.fasterxml.jackson.databind.node.ObjectNode)calls.get(calls.size()-1),"PASS");
            report.put("appSha256",AgentArtifactStore.sha256(files.get(FrontendWebsite.APP)));
            FrontendWebsite.testIsolated(files,root,json.writeValueAsString(Map.of("scenario",scenario,"criteria",request)));
            passed=true;
        } catch(RuntimeException failure) {
            String outcome=built?"FUNCTIONAL":failure instanceof AiService.GenerationTimeout?"TIMEOUT":
                    failure.getMessage()!=null && failure.getMessage().startsWith("Vite validation failed")?"BUNDLE":"NO_CANDIDATE";
            if(outcome.equals("BUNDLE") && !calls.isEmpty())
                gates((com.fasterxml.jackson.databind.node.ObjectNode)calls.get(calls.size()-1),outcome);
            failures.add(outcome);
        }
        report.put("elapsedMs",(System.nanoTime()-start)/1_000_000)
                .put("validatedSourceTypeScriptVite",built).put("functional",passed)
                .put("firstAttemptFunctional",passed && calls.size()==1).put("retryRecovered",passed && calls.size()==2);
        Files.writeString(out.resolve("result.json"),report.toPrettyString()+"\n",StandardOpenOption.CREATE_NEW);
    }
}
