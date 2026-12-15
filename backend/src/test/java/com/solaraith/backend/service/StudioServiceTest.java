package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.time.Duration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.entity.*;
import com.solaraith.backend.exception.DuplicateResourceException;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.repository.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionCallback;

class StudioServiceTest {
    private final ObjectMapper json = new ObjectMapper();
    private final MockEnvironment env = new MockEnvironment();
    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final ApplicationBuildRepository builds = mock(ApplicationBuildRepository.class);
    private final AiService ai = mock(AiService.class);
    private final StudioCompiler compiler = mock(StudioCompiler.class);
    private final StudioWorkflowService workflow = mock(StudioWorkflowService.class);
    private final StudioWorkflowExecutionService workflowExecution = mock(StudioWorkflowExecutionService.class);
    private final RemoteGenerationLimits limits = new RemoteGenerationLimits(env);
    private final UUID projectId=UUID.randomUUID(), owner=UUID.randomUUID();
    private final AtomicReference<ApplicationBuild> attempt = new AtomicReference<>();

    private StudioService fixture() {
        return fixture(Runnable::run,compiler);
    }

    @SuppressWarnings("unchecked")
    private StudioService fixture(Executor executor, StudioCompiler selectedCompiler) {
        var p = new Project("Fixture","Track instruments with name and owner",null);
        p.setId(projectId);
        p.setStudio(true);
        when(projects.lockOwned(projectId,owner)).thenReturn(Optional.of(p));
        var tx = mock(TransactionTemplate.class);
        when(tx.execute(any())).thenAnswer(i -> ((TransactionCallback<?>)i.getArgument(0)).doInTransaction(null));
        doAnswer(i->{((Consumer<?>)i.getArgument(0)).accept(null);return null;}).when(tx).executeWithoutResult(any());
        when(builds.saveAndFlush(any())).thenAnswer(i->{ApplicationBuild b=i.getArgument(0);attempt.set(b);return b;});
        when(builds.findById(any())).thenAnswer(i->Optional.ofNullable(attempt.get()));
        when(builds.findCancellationScopeById(any())).thenAnswer(i->{
            var b=attempt.get();
            if(b==null || !b.id.equals(i.getArgument(0))) return Optional.empty();
            return Optional.of(new ApplicationBuildRepository.CancellationScope() {
                public UUID getProjectId() { return projectId; }
                public UUID getWorkflowRunId() {
                    return b.getWorkflowRun()==null?null:b.getWorkflowRun().getId();
                }
            });
        });
        when(builds.lockForCancellation(any(),any())).thenAnswer(i->Optional.ofNullable(attempt.get()));
        when(ai.inference(GenerationCapability.WEBSITE,true)).thenReturn(
                new AiService.Inference("local-test",4096,1024,0.0,Duration.ofSeconds(10)));
        return new StudioService(projects,builds,tx,executor,json,selectedCompiler,env,
                limits,ai,new ProductInput(env),workflow,workflowExecution);
    }

    @Test void agentSourceNeverFallsThroughToRulesWhenOrchestrationIsDisabled() {
        var service=fixture();
        var request=new StudioService.Request(null,null,"Build a reading dashboard",false,StudioService.Mode.AGENTS);
        assertThrows(IllegalArgumentException.class,()->service.submit(projectId,owner,request));
        verifyNoInteractions(workflow,workflowExecution,compiler);
        assertNull(attempt.get());
    }

    @Test void explicitOfflineRulesDoNotPrepareRemoteWorkOrInvokeAgents() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","true");
        var service=fixture();
        when(compiler.compile(any(),any())).thenReturn(new StudioCompiler.Result(json.createObjectNode(),
                json.createArrayNode(),json.createObjectNode(),new WebsitePreview("script","style"),new byte[]{1}));
        var submission=service.submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Build a reading dashboard",false,StudioService.Mode.RULES));
        assertFalse(submission.authorizationRequired());
        assertEquals("COMPLETED",attempt.get().status);
        assertEquals(0,attempt.get().attempts);
        verifyNoInteractions(workflow,workflowExecution);
        verify(ai,never()).generateArtifact(any(),any(),any(),any());
    }

    @Test void nativeBuildCompilesAndPublishesWithoutCredentialsOrInference() throws Exception {
        Path root=Path.of("").toAbsolutePath();
        if(!Files.isRegularFile(root.resolve("backend/studio/build.mjs"))) root=root.getParent();
        var service=fixture(Runnable::run,new StudioCompiler(json,root.toString()));
        service.submit(projectId,owner,new StudioService.Request(null,null,
                "Track instruments with name, quantity and email. Require authentication.",false,StudioService.Mode.RULES));
        var release=attempt.get();
        assertEquals("COMPLETED",release.status,release.summary);
        var spec=json.readTree(release.specification);
        assertEquals("NATIVE",spec.at("/sage/provenance/policy").asText());
        assertEquals("deterministic",spec.at("/sage/provenance/planning").asText());
        assertEquals("authentication",spec.at("/sage/unsupported/0").asText());
        assertTrue(json.readTree(release.files).get("README.md").asText().contains("Authentication is unavailable."));
        assertTrue(release.archive.length>0);
        verifyNoInteractions(ai,workflow,workflowExecution);
    }

    @Test void orchestrationIsNotCreatedWithoutExplicitOptIn() {
        env.setProperty("SOLARAITH_INITIAL_REQUESTS","0");
        fixture().submit(projectId,owner,new StudioService.Request(null,null,"Track instruments",true));
        verifyNoInteractions(workflow,workflowExecution);
    }

    @Test void explicitOptInLinksAndPublishesOneStudioWorkflow() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        var service=fixture();
        var result=new StudioCompiler.Result(json.createObjectNode(),json.createArrayNode(),
                json.createObjectNode().put("src/App.tsx","source"),
                new WebsitePreview("script","style"),new byte[]{1,2,3});
        final UUID[] runId={null};
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            run.setStatus(WorkflowStatus.RUNNING);
            runId[0]=run.getId();
            build.linkWorkflow(run);
            return run;
        }).when(workflow).create(any(),any());
        when(workflowExecution.execute(eq(owner),eq(projectId),any(),any(),any(),any(),any())).thenReturn(result);
        when(builds.lockForCancellation(eq(projectId),any())).thenAnswer(call->attempt.get()==null
                ?Optional.empty():Optional.of(attempt.get()));

        service.submit(projectId,owner,new StudioService.Request(null,null,"Track instruments",false));

        assertNotNull(attempt.get());
        assertNotNull(attempt.get().getWorkflowRun());
        assertEquals(runId[0],attempt.get().getWorkflowRun().getId());
        assertEquals(1,attempt.get().number);
        assertEquals("COMPLETED",attempt.get().status);
        verify(workflowExecution).execute(eq(owner),eq(projectId),eq(runId[0]),any(),any(),any(),any());
        verify(workflow).finish(runId[0]);
    }

    @Test void remoteEnabledStudioSubmissionPreparesTheExactWorkflowWithoutDispatch() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","true");
        var preparedRun=new AtomicReference<WorkflowRun>();
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            preparedRun.set(run);
            build.linkWorkflow(run);
            return run;
        }).when(workflow).prepare(any(),any());

        var response=fixture().submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Track instruments",false));

        assertTrue(response.authorizationRequired());
        assertEquals("PREPARED",response.status());
        assertEquals(preparedRun.get().getId(),response.workflowRunId());
        assertEquals(WorkflowStatus.PENDING,preparedRun.get().getStatus());
        assertEquals("PREPARED",attempt.get().status);
        verify(workflowExecution,never()).execute(any(),any(),any(),any(),any(),any(),any());
        assertEquals("CONSENT_REQUIRED",assertThrows(AiService.GenerationFailure.class,
                ()->limits.withinWorkflow(projectId,response.workflowRunId(),limits::authorize)).category());
    }

    @Test void assistedTemplateWorkflowCarriesHybridPolicyOnlyAfterOwnerApproval() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","true");
        var service=fixture();
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            build.linkWorkflow(run);
            return run;
        }).when(workflow).prepare(any(),any());
        var prepared=service.submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Build a catalog",true,StudioService.Mode.RULES));
        assertTrue(prepared.authorizationRequired());
        assertEquals("PREPARED",attempt.get().status);
        assertThrows(IllegalArgumentException.class,()->service.authorizeAndStart(projectId,prepared.id(),owner,
                new StudioService.RemoteAuthorization(false)));
        verifyNoInteractions(ai,workflowExecution,compiler);
        when(workflowExecution.execute(eq(owner),eq(projectId),eq(prepared.workflowRunId()),any(),any(),any(),any()))
                .thenAnswer(call->{
                    limits.authorize();
                    assertEquals("HYBRID",call.<com.fasterxml.jackson.databind.JsonNode>getArgument(4).path("policy").asText());
                    return new StudioCompiler.Result(json.createObjectNode(),json.createArrayNode(),json.createObjectNode(),
                            new WebsitePreview("script","style"),new byte[]{1});
                });
        service.authorizeAndStart(projectId,prepared.id(),owner,new StudioService.RemoteAuthorization(true));
        assertEquals("COMPLETED",attempt.get().status);
    }

    @Test void remoteGenerationCannotUseTheLegacyUnlinkedStudioPath() throws Exception {
        env.setProperty("app.generation.remote.enabled","true");

        assertThrows(IllegalStateException.class,()->fixture().submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Build a catalog",true)));

        assertNull(attempt.get());
        verifyNoInteractions(workflowExecution,ai);
    }

    @Test void explicitAuthorizationStartsOnceAndGrantsOnlyThePreparedScope() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","true");
        var preparedRun=new AtomicReference<WorkflowRun>();
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            preparedRun.set(run);
            build.linkWorkflow(run);
            return run;
        }).when(workflow).prepare(any(),any());
        doAnswer(call->{
            preparedRun.get().setStatus(WorkflowStatus.RUNNING);
            return null;
        }).when(workflow).activate(any());
        var result=new StudioCompiler.Result(json.createObjectNode(),json.createArrayNode(),
                json.createObjectNode().put("src/App.tsx","source"),
                new WebsitePreview("script","style"),new byte[]{1,2,3});
        when(workflowExecution.execute(eq(owner),eq(projectId),any(),any(),any(),any(),any()))
                .thenAnswer(call->{
                    limits.authorize();
                    return result;
                });
        var service=fixture();
        var prepared=service.submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Track instruments",false));

        assertThrows(IllegalArgumentException.class,()->service.authorizeAndStart(projectId,prepared.id(),owner,
                new StudioService.RemoteAuthorization(false)));
        var started=service.authorizeAndStart(projectId,prepared.id(),owner,
                new StudioService.RemoteAuthorization(true));

        assertEquals("QUEUED",started.status());
        assertEquals(prepared.workflowRunId(),started.workflowRunId());
        assertEquals("COMPLETED",attempt.get().status);
        verify(workflowExecution).execute(eq(owner),eq(projectId),eq(prepared.workflowRunId()),
                any(),any(),any(),any());
        assertEquals("CONSENT_REQUIRED",assertThrows(AiService.GenerationFailure.class,
                ()->limits.withinWorkflow(projectId,prepared.workflowRunId(),limits::authorize)).category());
        assertThrows(DuplicateResourceException.class,()->service.authorizeAndStart(projectId,prepared.id(),owner,
                new StudioService.RemoteAuthorization(true)));
    }

    @Test void duplicateAuthorizationCannotQueueThePreparedWorkflowTwice() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","true");
        var preparedRun=new AtomicReference<WorkflowRun>();
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            preparedRun.set(run);
            build.linkWorkflow(run);
            return run;
        }).when(workflow).prepare(any(),any());
        doAnswer(call->{
            preparedRun.get().setStatus(WorkflowStatus.RUNNING);
            return null;
        }).when(workflow).activate(any());
        var scheduled=new AtomicReference<Runnable>();
        var service=fixture(scheduled::set,compiler);
        var prepared=service.submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Track instruments",false));

        service.authorizeAndStart(projectId,prepared.id(),owner,new StudioService.RemoteAuthorization(true));

        assertNotNull(scheduled.get());
        assertThrows(DuplicateResourceException.class,()->service.authorizeAndStart(projectId,prepared.id(),owner,
                new StudioService.RemoteAuthorization(true)));
        verify(workflowExecution,never()).execute(any(),any(),any(),any(),any(),any(),any());
    }

    @Test void cancellationOfPreparedWorkflowPreventsAuthorizationAndExecution() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","true");
        var preparedRun=new AtomicReference<WorkflowRun>();
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            preparedRun.set(run);
            build.linkWorkflow(run);
            return run;
        }).when(workflow).prepare(any(),any());
        var service=fixture();
        var prepared=service.submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Track instruments",false));
        when(projects.findByIdAndUserId(projectId,owner)).thenReturn(Optional.of(attempt.get().project));
        doAnswer(call->{
            preparedRun.get().setStatus(WorkflowStatus.CANCELLED);
            return null;
        }).when(workflow).fail(prepared.workflowRunId(),true);

        service.cancel(projectId,prepared.id(),owner);

        assertEquals("CANCELLED",attempt.get().status);
        assertEquals(WorkflowStatus.CANCELLED,preparedRun.get().getStatus());
        verify(workflow).fail(prepared.workflowRunId(),true);
        verify(workflowExecution,never()).execute(any(),any(),any(),any(),any(),any(),any());
        assertThrows(DuplicateResourceException.class,()->service.authorizeAndStart(projectId,prepared.id(),owner,
                new StudioService.RemoteAuthorization(true)));
    }

    @Test void cancellationAfterAuthorizationStopsQueuedRemoteExecution() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","true");
        var preparedRun=new AtomicReference<WorkflowRun>();
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            preparedRun.set(run);
            build.linkWorkflow(run);
            return run;
        }).when(workflow).prepare(any(),any());
        doAnswer(call->{
            preparedRun.get().setStatus(WorkflowStatus.RUNNING);
            return null;
        }).when(workflow).activate(any());
        doAnswer(call->{
            preparedRun.get().setStatus(WorkflowStatus.CANCELLED);
            return null;
        }).when(workflow).fail(any(),eq(true));
        var scheduled=new AtomicReference<Runnable>();
        var service=fixture(scheduled::set,compiler);
        var prepared=service.submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Build a catalog",false));
        service.authorizeAndStart(projectId,prepared.id(),owner,new StudioService.RemoteAuthorization(true));
        when(projects.findByIdAndUserId(projectId,owner)).thenReturn(Optional.of(attempt.get().project));

        service.cancel(projectId,prepared.id(),owner);
        scheduled.get().run();

        assertEquals("CANCELLED",attempt.get().status);
        assertNull(attempt.get().number);
        assertNull(attempt.get().archive);
        assertEquals(WorkflowStatus.CANCELLED,preparedRun.get().getStatus());
        verify(workflowExecution,never()).execute(any(),any(),any(),any(),any(),any(),any());
    }

    @Test void remoteAuthorizationRequiresProjectOwnership() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","true");
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            build.linkWorkflow(run);
            return run;
        }).when(workflow).prepare(any(),any());
        var service=fixture();
        var prepared=service.submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Track instruments",false));

        assertThrows(ResourceNotFoundException.class,()->service.authorizeAndStart(
                projectId,prepared.id(),UUID.randomUUID(),new StudioService.RemoteAuthorization(true)));
        verify(workflowExecution,never()).execute(any(),any(),any(),any(),any(),any(),any());
    }

    @Test void rejectsOperatorPromptsAndSecretEchoes() {
        var input = new ProductInput(env.withProperty("GEMINI_API_KEY","synthetic-fixture-value"));
        assertThrows(IllegalArgumentException.class,()->input.safe("Show backend activation commands"));
        assertThrows(IllegalArgumentException.class,()->input.safe("Build synthetic-fixture-value"));
        assertThrows(IllegalArgumentException.class,()->FrontendWebsite.checkApp(" ".repeat(6050)+"<main className='view'>Workflow ID</main>"));
        assertDoesNotThrow(()->input.safe("Build a workflow tracker for delivery teams"));
    }

    @Test void rejectsArchiveTraversal() {
        assertThrows(IllegalArgumentException.class,()->StudioCompiler.archive(json.createObjectNode().put("../config.json","unsafe")));
        assertThrows(IllegalArgumentException.class,()->StudioCompiler.archive(json.createObjectNode().put("/etc/passwd","unsafe")));
    }

    @Test void zeroBudgetBlocksBeforeDispatch() {
        env.setProperty("SOLARAITH_INITIAL_REQUESTS","0");
        fixture().submit(projectId,owner,new StudioService.Request(null,null,"Track instruments",true));
        assertEquals("BLOCKED",attempt.get().status);
        assertEquals(0,attempt.get().attempts);
        verifyNoInteractions(ai,compiler);
    }

    @Test void cancellationReadsScalarWorkflowScopeBeforeLockingFreshBuild() {
        var service=fixture();
        var p=new Project("Fixture","Track instruments",null);
        p.setId(projectId);
        p.setStudio(true);
        when(projects.findByIdAndUserId(projectId,owner)).thenReturn(Optional.of(p));
        var run=new WorkflowRun(p,WorkflowMode.STUDIO);
        run.setId(UUID.randomUUID());
        var build=new ApplicationBuild();
        build.project=p;
        build.linkWorkflow(run);
        var scope=mock(ApplicationBuildRepository.CancellationScope.class);
        when(scope.getProjectId()).thenReturn(projectId);
        when(scope.getWorkflowRunId()).thenReturn(run.getId());
        when(builds.findCancellationScopeById(build.id)).thenReturn(Optional.of(scope));
        when(builds.lockForCancellation(projectId,build.id)).thenReturn(Optional.of(build));

        service.cancel(projectId,build.id,owner);

        assertEquals("CANCELLED",build.status);
        verify(workflow).lockForUpdate(run.getId());
        verify(workflow).fail(run.getId(),true);
        verify(builds,never()).findByProjectIdAndId(projectId,build.id);
    }

    @Test void malformedMockResponseStopsAtRepairLimit() {
        env.setProperty("SOLARAITH_INITIAL_REQUESTS","3");
        env.setProperty("SOLARAITH_REPAIRS","1");
        when(ai.generateArtifact(anyString(),anyMap(),anyString(),any())).thenReturn(
                new AiService.ArtifactResult("{invalid","mock-fixture",10,3,"stop",2L));
        fixture().submit(projectId,owner,new StudioService.Request(null,null,"Track instruments",true));
        assertEquals("FAILED",attempt.get().status);
        assertEquals(2,attempt.get().attempts);
        assertNull(attempt.get().number);
        verify(ai,times(2)).generateArtifact(anyString(),anyMap(),anyString(),any());
        verifyNoInteractions(compiler);
    }

    @Test void mockedPlannerProposalChangesTheGeneratedSpecificationAndSource() throws Exception {
        when(ai.inference(GenerationCapability.WEBSITE,true)).thenReturn(
                new AiService.Inference("local-fixture",4096,1024,0.0,Duration.ofSeconds(10),"ollama"));
        when(ai.generateArtifact(anyString(),anyMap(),eq("studio/spec.json"),eq(GenerationCapability.WEBSITE)))
                .thenReturn(new AiService.ArtifactResult(
                        "{\"add\":[\"loans\"],\"collections\":[],\"theme\":\"green\",\"navigation\":\"sidebar\"}",
                        "mocked-ollama",120,30,"stop",3));
        Path current=Path.of("").toAbsolutePath().normalize();
        Path root=Files.isRegularFile(current.resolve("backend/studio/build.mjs"))?current:current.getParent();
        var actualCompiler=new StudioCompiler(json,root.toString());

        fixture(Runnable::run,actualCompiler).submit(projectId,owner,
                new StudioService.Request(null,null,"Build a personal workspace",true));

        assertEquals("COMPLETED",attempt.get().status);
        var specification=json.readTree(attempt.get().specification);
        assertEquals("ollama",specification.at("/sage/provenance/planning").asText());
        assertEquals("deterministic",specification.at("/sage/provenance/source").asText());
        assertTrue(specification.path("modules").toString().contains("loans"));
        assertEquals("green",specification.path("theme").asText());
        var source=json.readTree(attempt.get().files);
        assertTrue(source.path("src/model.json").asText().contains("\"loans\""));
        assertTrue(source.path("src/theme.css").asText().contains("--accent:#006951"));
        verify(ai).generateArtifact(anyString(),anyMap(),eq("studio/spec.json"),eq(GenerationCapability.WEBSITE));
    }

    @Test void plannerProviderFailureBlocksPublication() {
        when(ai.inference(GenerationCapability.WEBSITE,true)).thenReturn(
                new AiService.Inference("local-fixture",4096,1024,0.0,Duration.ofSeconds(10),"ollama"));
        when(ai.generateArtifact(anyString(),anyMap(),anyString(),any()))
                .thenThrow(new AiService.GenerationFailure("ollama","TRANSPORT","fixture failure"));

        fixture().submit(projectId,owner,new StudioService.Request(null,null,"Track a catalog",true));

        assertEquals("BLOCKED",attempt.get().status);
        assertNull(attempt.get().number);
        assertNull(attempt.get().archive);
        verifyNoInteractions(compiler);
    }

    @Test void failedCompilerCannotPromoteOrOverwriteParent() throws Exception {
        var service=fixture();
        var parent=new ApplicationBuild();
        parent.number=1;parent.files="{}";parent.specification="{}";parent.preview="prior preview";
        parent.archive=new byte[]{1,2,3};
        var row=mock(ApplicationBuildRepository.Info.class);
        when(row.getId()).thenReturn(parent.id);
        when(row.getNumber()).thenReturn(1);
        when(row.getFinished()).thenReturn(java.time.Instant.now());
        when(builds.findAllByProjectIdOrderByCreatedDesc(projectId)).thenReturn(List.of(row));
        when(builds.findByProjectIdAndId(projectId,parent.id)).thenReturn(Optional.of(parent));
        when(compiler.compile(any(),any())).thenThrow(new IllegalArgumentException("Validation exited 2 · error TS1005."));
        service.submit(projectId,owner,new StudioService.Request(parent.id,null,"Add a wishlist page",false));
        assertEquals("FAILED",attempt.get().status);
        assertNull(attempt.get().number);
        assertNull(attempt.get().archive);
        assertEquals("prior preview",parent.preview);
        assertArrayEquals(new byte[]{1,2,3},parent.archive);
        assertEquals(ProjectStatus.COMPLETED,attempt.get().project.getStatus());
        verifyNoInteractions(ai);
    }

    @Test void frontendRecoveryRequiresOwnershipPreparedAuthorizationAndSurvivesCancellationRules() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","true");
        var preparedRun=new AtomicReference<WorkflowRun>();
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            preparedRun.set(run);
            build.linkWorkflow(run);
            return run;
        }).when(workflow).prepare(any(),any());
        doAnswer(call->{
            preparedRun.get().setStatus(WorkflowStatus.RUNNING);
            return null;
        }).when(workflow).activate(any());
        doAnswer(call->{
            preparedRun.get().setStatus(WorkflowStatus.FAILED);
            return null;
        }).when(workflow).fail(any(),eq(false));
        doAnswer(call->{
            preparedRun.get().setStatus(WorkflowStatus.PENDING);
            return null;
        }).when(workflow).prepareFrontendRecovery(any());

        var service=fixture();
        var submitted=service.submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Build ReadFlow",false,StudioService.Mode.AGENTS));
        when(workflowExecution.execute(eq(owner),eq(projectId),any(),any(),any(),any(),any()))
                .thenThrow(new IllegalStateException("Artifact frontend/src/App.tsx (website) failed after 2 generation attempts. Last failure [TRANSIENT_HTTP_503]: Remote provider temporarily unavailable (HTTP 503)."));
        service.authorizeAndStart(projectId,submitted.id(),owner,new StudioService.RemoteAuthorization(true));
        assertEquals("FAILED",attempt.get().status);
        assertNull(attempt.get().number);

        // Wrong owner and wrong state cannot prepare recovery.
        assertThrows(ResourceNotFoundException.class,()->service.prepareFrontendRecovery(projectId,submitted.id(),UUID.randomUUID()));
        doThrow(new IllegalArgumentException("Invalid artifact.")).when(workflowExecution).verifyFrontendRecovery(eq(owner),eq(projectId),any());
        assertThrows(IllegalArgumentException.class,()->service.prepareFrontendRecovery(projectId,submitted.id(),owner));

        reset(workflowExecution);
        when(workflow.planningCompleted(submitted.workflowRunId())).thenReturn(true);
        var recovery=service.prepareFrontendRecovery(projectId,submitted.id(),owner);
        assertEquals("PREPARED",recovery.status());
        assertTrue(recovery.authorizationRequired());
        assertNull(attempt.get().finished);
        verify(workflowExecution).verifyFrontendRecovery(owner,projectId,attempt.get());
        verify(workflow).prepareFrontendRecovery(submitted.workflowRunId());
        // Cannot prepare recovery twice while PREPARED.
        assertThrows(IllegalArgumentException.class,()->service.prepareFrontendRecovery(projectId,submitted.id(),owner));

        var resumed=new StudioCompiler.Result(json.createObjectNode().put("agentSource",true),json.createArrayNode(),
                json.createObjectNode().put("src/App.tsx","recovered"),
                new WebsitePreview("script","style"),new byte[]{1,2,3});
        when(workflowExecution.execute(eq(owner),eq(projectId),eq(submitted.workflowRunId()),any(),any(),any(),any()))
                .thenAnswer(call->{
                    limits.authorize();
                    var input=(com.fasterxml.jackson.databind.node.ObjectNode)call.getArgument(4);
                    assertTrue(input.path("resumeFrontend").asBoolean());
                    return resumed;
                });

        var started=service.authorizeAndStart(projectId,submitted.id(),owner,new StudioService.RemoteAuthorization(true));
        assertEquals("QUEUED",started.status());
        assertEquals("COMPLETED",attempt.get().status);
        assertEquals(1,attempt.get().number);
    }

    @Test void frontendRecoveryWithoutRemoteStartsImmediately() throws Exception {
        env.setProperty("app.studio.orchestration.enabled","true");
        env.setProperty("app.generation.remote.enabled","false");
        var runRef=new AtomicReference<WorkflowRun>();
        doAnswer(call->{
            Project project=call.getArgument(0);
            ApplicationBuild build=call.getArgument(1);
            var run=new WorkflowRun(project,WorkflowMode.STUDIO);
            run.setId(UUID.randomUUID());
            run.setStatus(WorkflowStatus.RUNNING);
            runRef.set(run);
            build.linkWorkflow(run);
            return run;
        }).when(workflow).create(any(),any());
        doAnswer(call->{
            runRef.get().setStatus(WorkflowStatus.FAILED);
            return null;
        }).when(workflow).fail(any(),eq(false));
        doAnswer(call->{
            runRef.get().setStatus(WorkflowStatus.PENDING);
            return null;
        }).when(workflow).prepareFrontendRecovery(any());
        doAnswer(call->{
            runRef.get().setStatus(WorkflowStatus.RUNNING);
            return null;
        }).when(workflow).activate(any());
        when(workflowExecution.execute(eq(owner),eq(projectId),any(),any(),any(),any(),any()))
                .thenThrow(new IllegalArgumentException("Invalid source."))
                .thenReturn(new StudioCompiler.Result(json.createObjectNode(),json.createArrayNode(),
                        json.createObjectNode().put("src/App.tsx","source"),
                        new WebsitePreview("script","style"),new byte[]{1,2,3}));

        var service=fixture();
        var first=service.submitWithStatus(projectId,owner,
                new StudioService.Request(null,null,"Build ReadFlow",false,StudioService.Mode.AGENTS));
        assertEquals("FAILED",attempt.get().status);

        when(workflow.planningCompleted(first.workflowRunId())).thenReturn(true);
        var recovery=service.prepareFrontendRecovery(projectId,first.id(),owner);
        assertEquals("QUEUED",recovery.status());
        assertFalse(recovery.authorizationRequired());
        assertEquals("COMPLETED",attempt.get().status);
        assertEquals(1,attempt.get().number);
    }
}
