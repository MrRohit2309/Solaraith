package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static com.solaraith.backend.service.AgentArtifact.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.controller.*;
import com.solaraith.backend.dto.WorkflowTaskResponse;
import com.solaraith.backend.entity.*;
import com.solaraith.backend.exception.DuplicateResourceException;
import com.solaraith.backend.repository.*;
import com.solaraith.backend.security.UserPrincipal;
import java.time.Instant;
import java.util.*;
import java.util.zip.ZipInputStream;
import org.junit.jupiter.api.Test;

class StudioFoundationTest {
    private final UUID owner = UUID.randomUUID(), projectId = UUID.randomUUID(), runId = UUID.randomUUID();
    private final UserPrincipal user = new UserPrincipal(owner,"test","user@example.test","unused",List.of());
    private final Project project = new Project();
    private final WorkflowRunRepository runs = mock(WorkflowRunRepository.class);
    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final WorkflowTaskRepository tasks = mock(WorkflowTaskRepository.class);
    private final WorkflowExecutionService execution = mock(WorkflowExecutionService.class);
    private final WorkflowServiceImpl workflows = new WorkflowServiceImpl(runs,tasks,projects,null,execution,null);

    private WorkflowRun fixture(WorkflowMode mode) {
        project.setId(projectId);
        project.setStudio(mode == WorkflowMode.STUDIO);
        var run = new WorkflowRun(project, mode);
        run.setId(runId);
        run.setStatus(WorkflowStatus.RUNNING);
        for (var stage : TaskStage.values()) run.getTasks().add(new WorkflowTask(run,stage));
        when(projects.findByIdAndUserId(projectId,owner)).thenReturn(Optional.of(project));
        when(runs.findByIdForUpdate(runId)).thenReturn(Optional.of(run));
        when(runs.save(run)).thenReturn(run);
        return run;
    }

    @Test void studioIsReservedAtEveryEntryPoint() {
        var run = fixture(WorkflowMode.STUDIO);
        run.setStatus(WorkflowStatus.PENDING);
        when(projects.lockOwned(projectId,owner)).thenReturn(Optional.of(project));
        assertThrows(DuplicateResourceException.class, () -> workflows.createWorkflow(projectId,user,WorkflowMode.STUDIO));
        assertThrows(DuplicateResourceException.class, () -> workflows.startWorkflow(projectId,runId,user));
        run.setStatus(WorkflowStatus.FAILED);
        assertThrows(DuplicateResourceException.class, () -> workflows.retryWorkflow(projectId,runId,user));
        assertThrows(DuplicateResourceException.class, () -> workflows.updateWorkflowStatus(projectId,runId,WorkflowStatus.RUNNING,user));
        when(tasks.findByWorkflowRunIdAndStage(runId,TaskStage.REQUIREMENT)).thenReturn(Optional.of(run.getTasks().getFirst()));
        run.setStatus(WorkflowStatus.RUNNING);
        var stage = new WorkflowStageExecutionService(tasks,null,null,null,null,null,null,null,null,null,null);
        assertThrows(IllegalStateException.class, () -> stage.executeStage(projectId,runId,user,TaskStage.REQUIREMENT));
        verifyNoInteractions(execution);
        verify(runs,never()).save(any());
    }

    @Test void onlyNewAttemptsCanLinkSameProjectStudioRuns() {
        var build = new ApplicationBuild();
        build.project = project;
        assertNull(build.getWorkflowRun());
        assertThrows(IllegalArgumentException.class, () -> build.linkWorkflow(fixture(WorkflowMode.FULL_STACK)));
        var run = fixture(WorkflowMode.STUDIO);
        assertThrows(IllegalArgumentException.class, () -> build.linkWorkflow(new WorkflowRun(new Project(),WorkflowMode.STUDIO)));
        build.linkWorkflow(run);
        assertSame(run,build.getWorkflowRun());
        assertThrows(IllegalArgumentException.class, () -> build.linkWorkflow(run));
        var old = new ApplicationBuild();
        old.project = project;
        old.number = 1;
        assertThrows(IllegalArgumentException.class, () -> old.linkWorkflow(run));
        assertNull(old.getWorkflowRun());
    }

    @Test void linkedStudioRunTracksEightTasksAndBrowserDeferrals() {
        project.setId(projectId);
        project.setStudio(true);
        var build=new ApplicationBuild();
        build.project=project;
        var savedRuns=new ArrayList<WorkflowRun>();
        when(runs.saveAndFlush(any())).thenAnswer(invocation->{
            var run=(WorkflowRun)invocation.getArgument(0);
            run.setId(runId);
            savedRuns.add(run);
            return run;
        });
        when(runs.findByIdForUpdate(runId)).thenAnswer(invocation->Optional.of(savedRuns.getFirst()));
        var integration=new StudioWorkflowService(runs,tasks);
        var run=integration.create(project,build);
        when(tasks.findByWorkflowRunIdAndStage(eq(runId),any())).thenAnswer(invocation->
                run.getTasks().stream().filter(task->task.getStage()==invocation.getArgument(1)).findFirst());
        when(tasks.findByWorkflowRunId(runId)).thenReturn(run.getTasks());
        when(tasks.save(any())).thenAnswer(invocation->invocation.getArgument(0));
        when(tasks.saveAll(any())).thenAnswer(invocation->invocation.getArgument(0));

        assertSame(run,build.getWorkflowRun());
        assertEquals(8,run.getTasks().size());
        integration.start(runId,TaskStage.REQUIREMENT);
        integration.finishStage(runId,TaskStage.REQUIREMENT,TaskStatus.COMPLETED);
        for(var stage:TaskStage.values()) {
            if(stage==TaskStage.REQUIREMENT) continue;
            integration.start(runId,stage);
            integration.finishStage(runId,stage,
                    stage==TaskStage.BACKEND||stage==TaskStage.DATABASE?TaskStatus.DEFERRED:TaskStatus.COMPLETED);
        }
        integration.finish(runId);

        assertEquals(WorkflowStatus.COMPLETED,run.getStatus());
        assertEquals(2,run.getTasks().stream().filter(task->task.getStatus()==TaskStatus.DEFERRED).count());
        assertTrue(run.getTasks().stream().filter(WorkflowTask::canDefer)
                .allMatch(task->task.getOutcomeReason()==WorkflowTask.OutcomeReason.BROWSER_ONLY));
    }

    @Test void preparedStudioRunCannotExecuteUntilActivationAndDefersWithoutStartingAgents() {
        project.setId(projectId);
        project.setStudio(true);
        var build=new ApplicationBuild();
        build.project=project;
        var savedRuns=new ArrayList<WorkflowRun>();
        when(runs.saveAndFlush(any())).thenAnswer(invocation->{
            var run=(WorkflowRun)invocation.getArgument(0);
            run.setId(runId);
            savedRuns.add(run);
            return run;
        });
        when(runs.findByIdForUpdate(runId)).thenAnswer(invocation->Optional.of(savedRuns.getFirst()));
        var integration=new StudioWorkflowService(runs,tasks);
        var run=integration.prepare(project,build);
        when(tasks.findByWorkflowRunId(runId)).thenReturn(run.getTasks());
        when(tasks.findByWorkflowRunIdAndStage(eq(runId),any())).thenAnswer(invocation->
                run.getTasks().stream().filter(task->task.getStage()==invocation.getArgument(1)).findFirst());
        when(tasks.save(any())).thenAnswer(invocation->invocation.getArgument(0));

        assertEquals(WorkflowStatus.PENDING,run.getStatus());
        assertEquals(8,run.getTasks().size());
        assertTrue(run.getTasks().stream().allMatch(task->task.getStatus()==TaskStatus.WAITING));
        assertThrows(IllegalStateException.class,()->integration.start(runId,TaskStage.REQUIREMENT));

        integration.activate(runId);
        var deferred=integration.defer(runId,TaskStage.BACKEND);

        assertEquals(WorkflowStatus.RUNNING,run.getStatus());
        assertEquals(TaskStatus.DEFERRED,deferred.getStatus());
        assertEquals(WorkflowTask.OutcomeReason.BROWSER_ONLY,deferred.getOutcomeReason());
        assertThrows(IllegalStateException.class,()->integration.start(runId,TaskStage.BACKEND));
    }

    @Test void failedAndCancelledStudioRunsRetainOnlyExecutedOutcomes() {
        var run=fixture(WorkflowMode.STUDIO);
        var integration=new StudioWorkflowService(runs,tasks);
        var requirement=run.getTasks().getFirst();
        requirement.setStatus(TaskStatus.COMPLETED);
        var architecture=run.getTasks().get(1);
        architecture.setStatus(TaskStatus.RUNNING);
        when(tasks.findByWorkflowRunId(runId)).thenReturn(run.getTasks());
        when(tasks.saveAll(any())).thenAnswer(invocation->invocation.getArgument(0));
        integration.fail(runId,false);
        assertEquals(WorkflowStatus.FAILED,run.getStatus());
        assertEquals(TaskStatus.COMPLETED,requirement.getStatus());
        assertEquals(TaskStatus.FAILED,architecture.getStatus());
        assertEquals(TaskStatus.WAITING,run.getTasks().get(2).getStatus());

        var cancelled=fixture(WorkflowMode.STUDIO);
        var cancellation=new StudioWorkflowService(runs,tasks);
        var completed=cancelled.getTasks().getFirst();
        completed.setStatus(TaskStatus.COMPLETED);
        var active=cancelled.getTasks().get(1);
        active.setStatus(TaskStatus.RUNNING);
        when(tasks.findByWorkflowRunId(runId)).thenReturn(cancelled.getTasks());
        cancellation.fail(runId,true);
        assertEquals(WorkflowStatus.CANCELLED,cancelled.getStatus());
        assertEquals(TaskStatus.COMPLETED,completed.getStatus());
        assertEquals(TaskStatus.CANCELLED,active.getStatus());
        assertTrue(cancelled.getTasks().subList(2,8).stream()
                .allMatch(task->task.getStatus()==TaskStatus.CANCELLED));
    }

    @Test void completionNeedsEveryDistinctStageAndLegitimateDeferrals() {
        for (var mode : WorkflowMode.values()) {
            var run = fixture(mode);
            var all = run.getTasks();
            for (var task : all) task.setStatus(task.canDefer() ? TaskStatus.DEFERRED : TaskStatus.COMPLETED);
            assertEquals(WorkflowStatus.COMPLETED,WorkflowTaskServiceImpl.aggregate(run,all));
            assertEquals(WorkflowTask.OutcomeReason.DEPLOYMENT_DEFERRED,
                    WorkflowTaskResponse.fromEntity(all.getLast()).getOutcomeReason());
            assertEquals(WorkflowStatus.RUNNING,WorkflowTaskServiceImpl.aggregate(run,all.subList(1,8)));
            assertEquals(WorkflowStatus.RUNNING,WorkflowTaskServiceImpl.aggregate(run,Collections.nCopies(8,all.getFirst())));
            assertThrows(IllegalArgumentException.class,()->all.getFirst().setStatus(TaskStatus.DEFERRED));
            if (mode == WorkflowMode.FULL_STACK)
                assertThrows(IllegalArgumentException.class,()->all.get(3).setStatus(TaskStatus.DEFERRED));
            all.getFirst().setStatus(TaskStatus.FAILED);
            assertEquals(WorkflowStatus.FAILED,WorkflowTaskServiceImpl.aggregate(run,all));
            all.getFirst().setStatus(TaskStatus.CANCELLED);
            assertEquals(WorkflowStatus.CANCELLED,WorkflowTaskServiceImpl.aggregate(run,all));
            all.getFirst().setStatus(TaskStatus.COMPLETED);
            for (var terminal : List.of(WorkflowStatus.FAILED,WorkflowStatus.CANCELLED)) {
                run.setStatus(terminal);
                assertEquals(terminal,WorkflowTaskServiceImpl.aggregate(run,all));
            }
        }
    }

    @Test void browserOnlyWorkStillWritesDeferralReports() {
        var run = fixture(WorkflowMode.FRONTEND_FIRST);
        var artifacts = mock(WorkflowArtifactService.class);
        var status = mock(WorkflowTaskService.class);
        var worker = new WorkflowStageExecutionService(tasks,status,null,null,null,null,null,null,null,null,artifacts);
        for (var task : run.getTasks().stream().filter(WorkflowTask::canDefer).toList()) {
            task.setStatus(TaskStatus.RUNNING);
            when(tasks.findByWorkflowRunIdAndStage(runId,task.getStage())).thenReturn(Optional.of(task));
            worker.executeStage(projectId,runId,user,task.getStage());
            verify(artifacts).generateWebsite(task);
            assertEquals(TaskStatus.DEFERRED,task.getStatus());
            assertEquals(WorkflowTask.OutcomeReason.BROWSER_ONLY,task.getOutcomeReason());
            worker.executeStage(projectId,runId,user,task.getStage());
            verify(artifacts,times(1)).generateWebsite(task);
        }
    }

    @Test void cancellationPreservesFinishedWorkAndPreventsLateSuccess() {
        var run = fixture(WorkflowMode.FRONTEND_FIRST);
        run.getTasks().getFirst().setStatus(TaskStatus.COMPLETED);
        run.getTasks().get(1).setStatus(TaskStatus.RUNNING);
        workflows.updateWorkflowStatus(projectId,runId,WorkflowStatus.CANCELLED,user);
        assertEquals(TaskStatus.COMPLETED,run.getTasks().getFirst().getStatus());
        assertEquals(7,run.getTasks().stream().filter(t -> t.getStatus()==TaskStatus.CANCELLED).count());
        assertThrows(DuplicateResourceException.class,()->workflows.updateWorkflowStatus(projectId,runId,WorkflowStatus.COMPLETED,user));
        when(runs.findById(runId)).thenReturn(Optional.of(run));
        when(runs.lockCurrentStatus(runId)).thenReturn("CANCELLED");
        var writer = new WorkflowTaskServiceImpl(projects,runs,tasks,null);
        assertThrows(DuplicateResourceException.class, () ->
                writer.updateTaskStatus(projectId,runId,UUID.randomUUID(),TaskStatus.COMPLETED,user));
    }

    @Test void publicTaskUpdatesCannotForgeOutcomes() {
        var service = mock(WorkflowTaskService.class);
        var controller = new WorkflowTaskController(service);
        for (var outcome : List.of(TaskStatus.COMPLETED,TaskStatus.DEFERRED,TaskStatus.CANCELLED))
            assertThrows(DuplicateResourceException.class,()->controller.updateTaskStatus(projectId,runId,UUID.randomUUID(),outcome,user));
        verifyNoInteractions(service);
    }

    @Test void contractsRejectMissingDependenciesFalseClaimsAndUnsafePaths() {
        var now = Instant.now();
        assertThrows(IllegalArgumentException.class,()->new Source(Map.of("../outside","0".repeat(64))));
        assertThrows(IllegalArgumentException.class,()->new Ref(runId,Type.SOURCE,"wrong"));
        assertThrows(IllegalArgumentException.class,()->new Delivery("0".repeat(64),"1".repeat(64),false));
        assertThrows(IllegalArgumentException.class,()->new Plan(List.of(TaskStage.TESTING),List.of(TaskStage.FRONTEND)));
        assertThrows(IllegalArgumentException.class,()->new Review(List.of("R1"),List.of(),"invalid"));
        assertThrows(IllegalArgumentException.class,()->new Entry(Type.SPEC,List.of(),
                new Specification(List.of(),List.of("shop"),"0".repeat(64)),Method.DETERMINISTIC,Validation.PASSED,now,now,null,null));
        assertThrows(IllegalArgumentException.class,()->new Entry(Type.TESTS,Type.TESTS.requires.stream()
                .map(type->new Ref(UUID.randomUUID(),type,"1".repeat(64))).toList(),
                new Tests(true,true,false,BrowserCheck.DISABLED),Method.DETERMINISTIC,Validation.PASSED,now,now,null,null));
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",AgentArtifactStore.sha256("abc"));
    }

    @Test void historicalDeferralIsExplainedWithoutRewritingTheTask() {
        var run = fixture(WorkflowMode.FRONTEND_FIRST);
        var backend = run.getTasks().get(3);
        backend.setStatus(TaskStatus.COMPLETED);
        var dto = WorkflowTaskResponse.fromEntity(backend);
        assertEquals("COMPLETED",dto.getStatus());
        assertEquals(WorkflowTask.OutcomeReason.BROWSER_ONLY,dto.getOutcomeReason());
        assertNull(backend.getOutcomeReason());
        assertEquals(TaskStatus.COMPLETED,backend.getStatus());
    }

    @Test void legacyDeliveryCannotExposeReservedWorkflowArtifacts() {
        var run = fixture(WorkflowMode.STUDIO);
        when(runs.findById(runId)).thenReturn(Optional.of(run));
        var artifacts = mock(WorkflowArtifactService.class);
        var controller = new WorkflowArtifactController(workflows,artifacts);
        assertThrows(com.solaraith.backend.exception.ResourceNotFoundException.class,
                ()->controller.list(projectId,runId,user));
        assertThrows(com.solaraith.backend.exception.ResourceNotFoundException.class,
                ()->controller.download(projectId,runId,user));
        verifyNoInteractions(artifacts);
    }

    @Test void historicalSourceAndZipAreIndependentOfInternalMetadata() throws Exception {
        var json = new ObjectMapper();
        var service = mock(StudioService.class);
        var build = new ApplicationBuild();
        build.number = 1;
        build.prompt = "private prompt";
        build.stages = "private diagnostics";
        build.files = "{\"src/App.tsx\":\"public\"}";
        build.archive = StudioCompiler.archive(json.readTree(build.files));
        when(service.get(projectId,build.id,owner)).thenReturn(build);
        var controller = new StudioController(service,json);
        assertNull(build.getWorkflowRun());
        assertEquals(json.readTree(build.files),controller.source(projectId,build.id,user));
        try (var zip = new ZipInputStream(new java.io.ByteArrayInputStream(controller.download(projectId,build.id,user).getBody()))) {
            assertEquals("src/App.tsx",zip.getNextEntry().getName());
            assertEquals("public",new String(zip.readAllBytes(),java.nio.charset.StandardCharsets.UTF_8));
            assertNull(zip.getNextEntry());
        }
    }
}
