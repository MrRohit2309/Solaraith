package com.solaraith.backend.service;

import static com.solaraith.backend.service.AgentArtifact.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.entity.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class StudioWorkflowExecutionServiceTest {
    private final ObjectMapper json=new ObjectMapper();
    private final StudioWorkflowService workflow=mock(StudioWorkflowService.class);
    private final WorkflowStageExecutionService agents=mock(WorkflowStageExecutionService.class);
    private final AgentArtifactStore artifacts=mock(AgentArtifactStore.class);
    private final StudioCompiler compiler=mock(StudioCompiler.class);
    private final UUID owner=UUID.randomUUID(), projectId=UUID.randomUUID(), runId=UUID.randomUUID();
    private final StudioWorkflowExecutionService service=
            new StudioWorkflowExecutionService(workflow,agents,artifacts,compiler,json);

    @Test void executesApplicableAgentsAndPersistsHashLinkedStudioArtifacts() throws Exception {
        var fixture=fixture();
        when(compiler.plan(fixture.input())).thenReturn(fixture.spec());
        when(compiler.compile(eq(fixture.input()),any())).thenReturn(fixture.result());
        when(workflow.start(eq(runId),any())).thenAnswer(call->{
            var task=new WorkflowTask(new WorkflowRun(new Project(),WorkflowMode.STUDIO),call.getArgument(1));
            task.setId(UUID.randomUUID());
            task.setStatus(TaskStatus.RUNNING);
            return task;
        });
        when(workflow.defer(eq(runId),any())).thenAnswer(call->{
            var task=new WorkflowTask(new WorkflowRun(new Project(),WorkflowMode.STUDIO),call.getArgument(1));
            task.setId(UUID.randomUUID());
            task.setStatus(TaskStatus.DEFERRED);
            return task;
        });
        when(agents.executeStudioAgent(eq(runId),any(),anyString(),any())).thenReturn("validated agent report");
        when(artifacts.append(any(),any(),any())).thenAnswer(call->{
            var entry=(Entry)call.getArgument(2);
            return new Ref(UUID.randomUUID(),entry.type(),AgentArtifactStore.sha256(entry.output().toString()));
        });

        var progress=new ArrayList<String>();
        var result=service.execute(owner,projectId,runId,fixture.build(),fixture.input(),
                ignored->fixture.spec(),(name,log)->progress.add(name+": "+log));

        assertSame(fixture.result(),result);
        var stages=ArgumentCaptor.forClass(TaskStage.class);
        verify(agents,times(6)).executeStudioAgent(eq(runId),stages.capture(),anyString(),nullable(String.class));
        assertEquals(List.of(TaskStage.REQUIREMENT,TaskStage.ARCHITECTURE,TaskStage.FRONTEND,
                TaskStage.TESTING,TaskStage.CODE_REVIEW,TaskStage.DEVOPS),stages.getAllValues());
        verify(agents,never()).executeStudioAgent(eq(runId),eq(TaskStage.BACKEND),anyString(),any());
        verify(agents,never()).executeStudioAgent(eq(runId),eq(TaskStage.DATABASE),anyString(),any());
        verify(workflow).defer(runId,TaskStage.BACKEND);
        verify(workflow).defer(runId,TaskStage.DATABASE);
        assertTrue(progress.stream().anyMatch(line->line.contains("no backend services are generated")));
        assertTrue(progress.stream().anyMatch(line->line.contains("no application database is generated")));

        var entries=ArgumentCaptor.forClass(Entry.class);
        verify(artifacts,times(9)).append(any(),any(),entries.capture());
        assertEquals(List.of(Type.REQUIREMENTS,Type.SPEC,Type.PLAN,Type.SOURCE,Type.BACKEND,
                Type.DATABASE,Type.TESTS,Type.REVIEW,Type.DELIVERY),
                entries.getAllValues().stream().map(Entry::type).toList());
        var backend=entries.getAllValues().stream().filter(entry->entry.type()==Type.BACKEND).findFirst().orElseThrow();
        var database=entries.getAllValues().stream().filter(entry->entry.type()==Type.DATABASE).findFirst().orElseThrow();
        assertEquals(Validation.DEFERRED,backend.validation());
        assertEquals(Diagnostic.BROWSER_ONLY,backend.diagnostic());
        assertEquals(Validation.DEFERRED,database.validation());
        assertEquals(Diagnostic.BROWSER_ONLY,database.diagnostic());
        var review=entries.getAllValues().stream().filter(entry->entry.type()==Type.REVIEW).findFirst().orElseThrow();
        assertEquals(AgentArtifactStore.sha256("validated agent report"),
                ((Review)review.output()).reportSha256());
        assertTrue(entries.getAllValues().getLast().output() instanceof Delivery delivery
                && delivery.deploymentDeferred());
        var reviewedSource=ArgumentCaptor.forClass(String.class);
        verify(agents).executeStudioAgent(eq(runId),eq(TaskStage.CODE_REVIEW),anyString(),reviewedSource.capture());
        assertTrue(reviewedSource.getValue().contains("--- src/App.tsx ---"));
        verify(workflow,never()).finishStage(runId,TaskStage.DEVOPS,TaskStatus.COMPLETED);
    }

    @Test void legacyWorkerRejectsReviewBuildBeforeAnyAgentOrCompilerCall() throws Exception {
        var fixture=fixture();
        fixture.build().generator=StageReviewService.PREFIX+"AI agents";
        assertThrows(IllegalStateException.class,()->service.execute(owner,projectId,runId,fixture.build(),
                fixture.input(), ignored->fixture.spec(), (step,log)->{}));
        verifyNoInteractions(workflow,agents,artifacts,compiler);
    }

    @Test void compilerFailureStopsBeforeTestReviewAndDeliveryAgents() throws Exception {
        var fixture=fixture();
        when(compiler.plan(fixture.input())).thenReturn(fixture.spec());
        when(workflow.start(eq(runId),any())).thenAnswer(call->{
            var task=new WorkflowTask(new WorkflowRun(new Project(),WorkflowMode.STUDIO),call.getArgument(1));
            task.setId(UUID.randomUUID());
            task.setStatus(TaskStatus.RUNNING);
            return task;
        });
        when(agents.executeStudioAgent(eq(runId),any(),anyString(),any())).thenReturn("agent report");
        when(artifacts.append(any(),any(),any())).thenAnswer(call->{
            var entry=(Entry)call.getArgument(2);
            return new Ref(UUID.randomUUID(),entry.type(),AgentArtifactStore.sha256(entry.output().toString()));
        });
        when(compiler.compile(eq(fixture.input()),any())).thenThrow(new IllegalArgumentException("TypeScript failed."));

        assertThrows(IllegalArgumentException.class,()->service.execute(owner,projectId,runId,
                fixture.build(),fixture.input(),ignored->fixture.spec(),(name,log)->{}));

        verify(agents).executeStudioAgent(eq(runId),eq(TaskStage.FRONTEND),
                eq("Studio product request:\nBuild a campus library"),isNull());
        verify(agents,never()).executeStudioAgent(eq(runId),eq(TaskStage.TESTING),anyString(),any());
        verify(agents,never()).executeStudioAgent(eq(runId),eq(TaskStage.CODE_REVIEW),anyString(),any());
        verify(agents,never()).executeStudioAgent(eq(runId),eq(TaskStage.DEVOPS),anyString(),any());
        verify(workflow,never()).finishStage(any(),eq(TaskStage.DEVOPS),any());
    }

    @Test void verifyFrontendRecoveryRejectsTamperedOrIncompleteArtifacts() {
        var project=new Project("ReadFlow","ReadFlow",null);
        project.setId(projectId);
        project.setStudio(true);
        var build=new ApplicationBuild();
        build.project=project;
        var run=new WorkflowRun(project,WorkflowMode.STUDIO);
        run.setId(runId);
        build.linkWorkflow(run);
        var scope=new AgentArtifactStore.Scope(owner,projectId,build.id,runId);
        var reqRef=new Ref(UUID.randomUUID(),Type.REQUIREMENTS,AgentArtifactStore.sha256("req"));
        var specRef=new Ref(UUID.randomUUID(),Type.SPEC,AgentArtifactStore.sha256("spec"));
        var planRef=new Ref(UUID.randomUUID(),Type.PLAN,AgentArtifactStore.sha256("plan"));
        var now=java.time.Instant.now();

        when(artifacts.existingTypes(scope)).thenReturn(Set.of(Type.REQUIREMENTS,Type.SPEC,Type.PLAN,Type.SOURCE));
        assertThrows(IllegalArgumentException.class,()->service.verifyFrontendRecovery(owner,projectId,build));

        when(artifacts.existingTypes(scope)).thenReturn(Set.of(Type.REQUIREMENTS,Type.SPEC,Type.PLAN));
        when(artifacts.find(scope,Type.REQUIREMENTS)).thenReturn(reqRef);
        when(artifacts.find(scope,Type.SPEC)).thenReturn(specRef);
        when(artifacts.find(scope,Type.PLAN)).thenReturn(planRef);
        when(artifacts.read(scope,reqRef)).thenReturn(new Entry(Type.REQUIREMENTS,List.of(),
                new Requirements(List.of("purpose: ReadFlow"),List.of()),Method.AI_ASSISTED,Validation.PASSED,
                now,now,null,new Usage("ollama","llama3.2",1,10,5)));
        when(artifacts.read(scope,specRef)).thenReturn(new Entry(Type.SPEC,List.of(reqRef),
                new Specification(List.of("components: Grid"),List.of("home"),"0".repeat(64)),
                Method.AI_ASSISTED,Validation.PASSED,now,now,null,new Usage("ollama","llama3.2",1,10,5)));
        when(artifacts.read(scope,planRef)).thenReturn(new Entry(Type.PLAN,List.of(specRef),
                new Plan(List.of(TaskStage.REQUIREMENT,TaskStage.ARCHITECTURE,TaskStage.FRONTEND,
                        TaskStage.TESTING,TaskStage.CODE_REVIEW,TaskStage.DEVOPS),
                        List.of(TaskStage.BACKEND,TaskStage.DATABASE)),
                Method.DETERMINISTIC,Validation.PASSED,now,now,null,null));

        assertThrows(IllegalArgumentException.class,()->service.verifyFrontendRecovery(owner,projectId,build));
    }

    @Test void recoversFromSimulatedHttp503AndCompletesWithValidAiWebsiteFixture() throws Exception {
        var currentPath=java.nio.file.Path.of("").toAbsolutePath().normalize();
        var root=java.nio.file.Files.isRegularFile(currentPath.resolve("backend/studio/plan.mjs"))
                ?currentPath:currentPath.getParent();
        var env=new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.generation.remote.enabled","true")
                .withProperty("app.generation.remote.gemini-free-tier","true")
                .withProperty("SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED","true")
                .withProperty("app.generation.remote.gemini-daily-limit","20")
                .withProperty("app.generation.remote.gemini-daily-remaining","6")
                .withProperty("app.generation.remote.endpoint",OpenAiCompatibleGenerationProvider.GEMINI_ENDPOINT)
                .withProperty("app.generation.remote.model",OpenAiCompatibleGenerationProvider.GEMINI_MODEL)
                .withProperty("app.generation.remote.output-limit-field","max_tokens")
                .withProperty("app.generation.remote.max-requests","6")
                .withProperty("app.generation.remote.max-tokens","120000")
                .withProperty("app.generation.remote.max-estimated-cost-usd","0")
                .withProperty("app.generation.remote.input-usd-per-million-tokens","0")
                .withProperty("app.generation.remote.output-usd-per-million-tokens","0")
                .withProperty("GEMINI_API_KEY","synthetic-key")
                .withProperty("app.generation.capabilities.website.provider","openai-compatible")
                .withProperty("app.generation.capabilities.website.context","12000")
                .withProperty("app.generation.capabilities.website.max-output","8192");

        var clock=new java.util.concurrent.atomic.AtomicLong();
        var delays=new ArrayList<Long>();
        var limits=new RemoteGenerationLimits(env,clock::get,nanos->{delays.add(nanos);clock.addAndGet(nanos);});

        var project=new Project("ReadFlow","Create ReadFlow, a responsive reading dashboard with search and status filters.",null);
        project.setId(projectId);
        project.setStudio(true);
        var run=new WorkflowRun(project,WorkflowMode.STUDIO);
        run.setId(runId);
        run.setStatus(WorkflowStatus.RUNNING);
        var tasksByStage=new EnumMap<TaskStage,WorkflowTask>(TaskStage.class);
        for(var stage:TaskStage.values()) {
            var t=new WorkflowTask(run,stage);
            t.setId(UUID.randomUUID());
            tasksByStage.put(stage,t);
        }
        var build=new ApplicationBuild();
        build.project=project;
        build.generator="AI Agent Development";
        build.prompt=project.getDescription();
        build.linkWorkflow(run);

        var localOllama=mock(GenerationProvider.class);
        when(localOllama.id()).thenReturn("ollama");
        when(localOllama.generate(any())).thenAnswer(call->{
            var req=(GenerationProvider.Request)call.getArgument(0);
            if(req.capability()==GenerationCapability.REQUIREMENTS) {
                return new GenerationProvider.Response(
                        "{\"purpose\":\"ReadFlow reading tracker\",\"users\":\"Readers\",\"features\":\"Six books, search, filter, add, remove\",\"quality\":\"Responsive\",\"pages\":\"Dashboard\",\"navigation\":\"Top bar\",\"interactions\":\"Search and add book\",\"data\":\"localStorage\",\"validation\":\"Required fields\",\"acceptance\":\"Search by title and toggle add book form\",\"limitations\":\"Browser only\"}",
                        "llama3.2",110,45,"stop");
            }
            if(req.capability()==GenerationCapability.ARCHITECTURE) {
                return new GenerationProvider.Response(
                        "{\"components\":\"LibraryGrid and BookForm\",\"routes\":\"/\",\"state\":\"books, query, status\",\"dataFlow\":\"React state to localStorage\",\"plan\":\"Single-file App.tsx and styles.css\",\"clickInteraction\":\"Toggle add book form\"}",
                        "llama3.2",130,50,"stop");
            }
            if(req.capability()==GenerationCapability.CODE_REVIEW) {
                return new GenerationProvider.Response(
                        "{\"coverage\":\"All criteria verified\",\"quality\":\"Clean modular TSX\",\"security\":\"No network or injection risks\",\"errorHandling\":\"Safe empty filter state\",\"accessibility\":\"Aria labels present\",\"findings\":\"All ReadFlow criteria and browser checks verified.\",\"verdict\":\"APPROVE\"}",
                        "llama3.2",140,35,"stop");
            }
            throw new AssertionError("Unexpected local capability "+req.capability());
        });

        String validApp="""
                import { useState } from 'react';
                const INITIAL = [
                  { title: 'Dune', author: 'Frank Herbert', status: 'Reading' },
                  { title: 'Emma', author: 'Jane Austen', status: 'Finished' }
                ];
                export default function App() {
                  const [books, setBooks] = useState(INITIAL);
                  const [query, setQuery] = useState('');
                  const [open, setOpen] = useState(false);
                  const visible = books.filter(b => (b.title + ' ' + b.author).toLowerCase().includes(query.toLowerCase()));
                  return (
                    <main className="readflow-shell">
                      <h1>ReadFlow</h1>
                      <input type="search" aria-label="Search" value={query} onChange={e => setQuery(e.target.value)} />
                      <button data-testid="primary-action" onClick={() => setOpen(!open)}>{open ? 'Close' : 'Add Book'}</button>
                      {open && <p>New book form open</p>}
                      <section className="book-grid">
                        {visible.map((b, i) => <article key={i} className="book-card"><h2>{b.title}</h2><p>{b.author}</p></article>)}
                      </section>
                      <button onClick={() => setBooks(books)}>Total {books.length}</button>
                    </main>
                  );
                }
                """;
        String validCss=".readflow-shell { max-width: 1100px; margin: 0 auto; padding: 1rem; } .book-grid { display: grid; gap: 1rem; } .book-card { padding: 1rem; border: 1px solid #d4af37; }";
        @SuppressWarnings("unchecked")
        var transport=mock(OpenAiCompatibleGenerationProvider.Transport.class);
        @SuppressWarnings("unchecked")
        java.net.http.HttpResponse<byte[]> resp503=mock(java.net.http.HttpResponse.class);
        when(resp503.statusCode()).thenReturn(503);
        when(resp503.body()).thenReturn("Service Unavailable".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        @SuppressWarnings("unchecked")
        java.net.http.HttpResponse<byte[]> respApp=mock(java.net.http.HttpResponse.class);
        when(respApp.statusCode()).thenReturn(200);
        when(respApp.body()).thenReturn(json.writeValueAsBytes(Map.of("model","gemini-3.5-flash-lite",
                "choices",List.of(Map.of("message",Map.of("content",json.writeValueAsString(Map.of("source",validApp))),"finish_reason","stop")),
                "usage",Map.of("prompt_tokens",400,"completion_tokens",320))));
        @SuppressWarnings("unchecked")
        java.net.http.HttpResponse<byte[]> respCss=mock(java.net.http.HttpResponse.class);
        when(respCss.statusCode()).thenReturn(200);
        when(respCss.body()).thenReturn(json.writeValueAsBytes(Map.of("model","gemini-3.5-flash-lite",
                "choices",List.of(Map.of("message",Map.of("content",json.writeValueAsString(Map.of("source",validCss))),"finish_reason","stop")),
                "usage",Map.of("prompt_tokens",250,"completion_tokens",120))));
        when(transport.send(any())).thenReturn(resp503,resp503,respApp,respCss);

        var aiService=new AiService(localOllama,new OpenAiCompatibleGenerationProvider(env,limits,json,transport),"llama3.2",env);

        var storedFiles=new ArrayList<GeneratedFile>();
        var fileRepo=mock(com.solaraith.backend.repository.GeneratedFileRepository.class);
        when(fileRepo.findByWorkflowRunId(runId)).thenAnswer(c->List.copyOf(storedFiles));
        var checkpoints=mock(WorkflowArtifactCheckpoint.class);
        doAnswer(call->{
            String path=call.getArgument(2);
            String content=call.getArgument(3);
            var source=(GeneratedFile.GenerationSource)call.getArgument(4);
            var gf=new GeneratedFile(project,path,"ts",content,1);
            gf.setWorkflowRun(run);
            gf.setGenerationSource(source);
            storedFiles.removeIf(existing->existing.getPath().equals(path));
            storedFiles.add(gf);
            return null;
        }).when(checkpoints).save(eq(runId),any(),anyString(),anyString(),any(GeneratedFile.GenerationSource.class));
        doAnswer(call->{
            String path=call.getArgument(2);
            String content=call.getArgument(3);
            var source=(GeneratedFile.GenerationSource)call.getArgument(4);
            String fp=call.getArgument(5);
            var gf=new GeneratedFile(project,path,"ts",content,1);
            gf.setWorkflowRun(run);
            gf.setGenerationSource(source);
            gf.setDependencyFingerprint(fp);
            storedFiles.removeIf(existing->existing.getPath().equals(path));
            storedFiles.add(gf);
            return null;
        }).when(checkpoints).save(eq(runId),any(),anyString(),anyString(),any(GeneratedFile.GenerationSource.class),nullable(String.class));
        doAnswer(call->{
            String path=call.getArgument(2);
            String content=call.getArgument(3);
            String fp=call.getArgument(4);
            var gf=new GeneratedFile(project,path,"ts",content,1);
            gf.setWorkflowRun(run);
            gf.setGenerationSource(GeneratedFile.GenerationSource.AI);
            gf.setDependencyFingerprint(fp);
            storedFiles.removeIf(existing->existing.getPath().equals(path));
            storedFiles.add(gf);
            return null;
        }).when(checkpoints).save(eq(runId),any(),anyString(),anyString(),anyString());
        doAnswer(call->{
            String path=call.getArgument(2);
            String content=call.getArgument(3);
            var gf=new GeneratedFile(project,path,"ts",content,1);
            gf.setWorkflowRun(run);
            gf.setGenerationSource(GeneratedFile.GenerationSource.AI);
            storedFiles.removeIf(existing->existing.getPath().equals(path));
            storedFiles.add(gf);
            return null;
        }).when(checkpoints).save(eq(runId),any(),anyString(),anyString());
        var recordedFailures=new ArrayList<WorkflowArtifactCheckpoint.FailureDiagnostic>();
        doAnswer(call->{recordedFailures.add(call.getArgument(2));return null;})
                .when(checkpoints).recordFailure(eq(runId),any(),any());

        var artifactService=new WorkflowArtifactService(aiService,fileRepo,json,checkpoints,null);
        org.springframework.test.util.ReflectionTestUtils.setField(artifactService,"websiteToolingRoot",root.toString());

        var logRepo=mock(com.solaraith.backend.repository.AgentLogRepository.class);
        var taskRepo=mock(com.solaraith.backend.repository.WorkflowTaskRepository.class);
        var reqAgent=new RequirementAgentService(aiService,logRepo);
        var archAgent=new ArchitectureAgentService(aiService,logRepo,taskRepo);
        var frontAgent=new FrontendAgentService(aiService,logRepo,taskRepo);
        var testAgent=mock(TestingAgentService.class);
        when(testAgent.website(any(),anyMap(),eq(root),anyString())).thenAnswer(call->
                FrontendWebsite.buildIsolated(call.getArgument(1),root,null));
        var reviewAgent=new CodeReviewAgentService(aiService,logRepo,taskRepo);
        var devOpsAgent=new DevOpsAgentService(aiService,logRepo,taskRepo);
        var stageExec=new WorkflowStageExecutionService(taskRepo,null,reqAgent,archAgent,frontAgent,
                null,null,testAgent,reviewAgent,devOpsAgent,artifactService);

        var runRepo=mock(com.solaraith.backend.repository.WorkflowRunRepository.class);
        when(runRepo.findByIdForUpdate(runId)).thenReturn(Optional.of(run));
        when(runRepo.save(any())).thenAnswer(c->c.getArgument(0));
        when(taskRepo.findByWorkflowRunId(runId)).thenAnswer(c->List.copyOf(tasksByStage.values()));
        when(taskRepo.findByWorkflowRunIdAndStage(eq(runId),any())).thenAnswer(c->Optional.of(tasksByStage.get(c.getArgument(1))));
        when(taskRepo.save(any())).thenAnswer(c->c.getArgument(0));
        when(taskRepo.saveAll(any())).thenAnswer(c->c.getArgument(0));
        var realWorkflow=new StudioWorkflowService(runRepo,taskRepo);

        var persistedArtifacts=new LinkedHashMap<Type,Map.Entry<Ref,Entry>>();
        var artifactStore=mock(AgentArtifactStore.class);
        when(artifactStore.append(any(),any(),any())).thenAnswer(call->{
            var entry=(Entry)call.getArgument(2);
            var ref=new Ref(UUID.randomUUID(),entry.type(),AgentArtifactStore.sha256(entry.output().toString()));
            persistedArtifacts.put(entry.type(),Map.entry(ref,entry));
            return ref;
        });
        when(artifactStore.existingTypes(any())).thenAnswer(call->Set.copyOf(persistedArtifacts.keySet()));
        when(artifactStore.find(any(),any())).thenAnswer(call->persistedArtifacts.get(call.getArgument(1)).getKey());
        when(artifactStore.read(any(),any())).thenAnswer(call->{
            Ref r=call.getArgument(1);
            return persistedArtifacts.get(r.type()).getValue();
        });

        var realExec=new StudioWorkflowExecutionService(realWorkflow,stageExec,artifactStore,compiler,json);

        var initialInput=json.createObjectNode().put("name","ReadFlow").put("key",projectId.toString())
                .put("prompt",build.prompt).put("agentSource",true).put("resumeFrontend",false);

        limits.approveWorkflow(projectId,runId);
        var failure=assertThrows(IllegalStateException.class,()->limits.withinWorkflow(projectId,runId,()->{
            try { realExec.execute(owner,projectId,runId,build,initialInput,ignored->null,(n,l)->{}); }
            catch(Exception e) {
                if(e instanceof RuntimeException rt) throw rt;
                throw new RuntimeException(e);
            }
        }));
        assertTrue(failure.getMessage().contains("TRANSIENT_HTTP_503"));
        assertTrue(recordedFailures.stream().allMatch(d->"TRANSIENT_HTTP_503".equals(d.category())));
        realWorkflow.fail(runId,false);

        assertEquals(TaskStatus.COMPLETED,tasksByStage.get(TaskStage.REQUIREMENT).getStatus());
        assertEquals(TaskStatus.COMPLETED,tasksByStage.get(TaskStage.ARCHITECTURE).getStatus());
        assertEquals(TaskStatus.FAILED,tasksByStage.get(TaskStage.FRONTEND).getStatus());
        assertEquals(Set.of(Type.REQUIREMENTS,Type.SPEC,Type.PLAN),persistedArtifacts.keySet());
        assertEquals(2,limits.geminiRequestCount());

        // Prepare and authorize recovery without rerunning Requirement or Architecture.
        realExec.verifyFrontendRecovery(owner,projectId,build);
        realWorkflow.prepareFrontendRecovery(runId);
        realWorkflow.activate(runId);
        limits.approveRecovery(projectId,runId);
        var resumeInput=json.createObjectNode().put("name","ReadFlow").put("key",projectId.toString())
                .put("prompt",build.prompt).put("agentSource",true).put("resumeFrontend",true);

        var resultRef=new java.util.concurrent.atomic.AtomicReference<StudioCompiler.Result>();
        limits.withinWorkflow(projectId,runId,()->{
            try {
                resultRef.set(realExec.execute(owner,projectId,runId,build,resumeInput,ignored->null,(n,l)->{}));
            } catch(Exception e) { throw new RuntimeException(e); }
        });
        realWorkflow.finish(runId);

        assertNotNull(resultRef.get());
        assertEquals(validApp,resultRef.get().files().path("src/App.tsx").asText());
        assertEquals(validCss,resultRef.get().files().path("src/styles.css").asText());
        assertTrue(resultRef.get().zip().length>0);
        assertEquals(WorkflowStatus.COMPLETED,run.getStatus());
        assertEquals(TaskStatus.DEFERRED,tasksByStage.get(TaskStage.BACKEND).getStatus());
        assertEquals(TaskStatus.DEFERRED,tasksByStage.get(TaskStage.DATABASE).getStatus());
        assertEquals(4,limits.geminiRequestCount());
        // Ollama was called 3 times total (Req, Arch, CodeReview) - never rerun for Req or Arch on recovery.
        verify(localOllama,times(3)).generate(any());
        // Exponential backoff waited 10s, 20s (after 2nd 503), and 5s (Gemini pacing before CSS).
        assertEquals(List.of(
                java.util.concurrent.TimeUnit.SECONDS.toNanos(10),
                java.util.concurrent.TimeUnit.SECONDS.toNanos(20),
                java.util.concurrent.TimeUnit.SECONDS.toNanos(5)),delays);
    }

    private Fixture fixture() throws Exception {
        var spec=json.createObjectNode();
        spec.putArray("modules").add("catalog");
        spec.putArray("routes").add("catalog");
        spec.putArray("criteria").add("Open catalog").add("Exercise catalog");
        spec.putArray("limitations").add("Browser demonstration only.");
        var files=json.createObjectNode();
        files.put("src/App.tsx","app source");
        files.put("src/logic.ts","logic source");
        files.put("src/storage.ts","storage source");
        files.put("src/Records.tsx","records source");
        files.put("test.mjs","test source");
        var result=new StudioCompiler.Result(spec,json.createArrayNode(),files,
                new WebsitePreview("script","style"),new byte[]{1,2,3});
        var input=json.createObjectNode().put("name","Fixture").put("key",projectId.toString())
                .put("prompt","Build a campus library").put("browser",false);
        var build=new ApplicationBuild();
        return new Fixture(input,spec,result,build);
    }

    private record Fixture(com.fasterxml.jackson.databind.node.ObjectNode input, JsonNode spec,
            StudioCompiler.Result result, ApplicationBuild build) {}
}
