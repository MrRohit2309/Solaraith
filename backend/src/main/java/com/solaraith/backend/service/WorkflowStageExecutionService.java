package com.solaraith.backend.service;

import java.util.UUID;
import java.util.function.Function;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.solaraith.backend.entity.TaskStage;
import com.solaraith.backend.entity.TaskStatus;
import com.solaraith.backend.entity.WorkflowTask;
import com.solaraith.backend.entity.WorkflowMode;
import com.solaraith.backend.entity.WorkflowStatus;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.repository.WorkflowTaskRepository;
import com.solaraith.backend.security.UserPrincipal;

@Service
public class WorkflowStageExecutionService {

    private final WorkflowTaskRepository workflowTaskRepository;
    private final WorkflowTaskService workflowTaskService;
    private final RequirementAgentService requirementAgentService;
    private final ArchitectureAgentService architectureAgentService;
    private final FrontendAgentService frontendAgentService;
    private final BackendAgentService backendAgentService;
    private final DatabaseAgentService databaseAgentService;
    private final TestingAgentService testingAgentService;
    private final CodeReviewAgentService codeReviewAgentService;
    private final DevOpsAgentService devOpsAgentService;
    private final WorkflowArtifactService artifacts;

    public WorkflowStageExecutionService(
            WorkflowTaskRepository workflowTaskRepository,
            WorkflowTaskService workflowTaskService,
            RequirementAgentService requirementAgentService,
            ArchitectureAgentService architectureAgentService,
            FrontendAgentService frontendAgentService,
            BackendAgentService backendAgentService,
            DatabaseAgentService databaseAgentService,
            TestingAgentService testingAgentService,
            CodeReviewAgentService codeReviewAgentService,
            DevOpsAgentService devOpsAgentService,
            WorkflowArtifactService artifacts
    ) {
        this.workflowTaskRepository = workflowTaskRepository;
        this.workflowTaskService = workflowTaskService;
        this.requirementAgentService = requirementAgentService;
        this.architectureAgentService = architectureAgentService;
        this.frontendAgentService = frontendAgentService;
        this.backendAgentService = backendAgentService;
        this.databaseAgentService = databaseAgentService;
        this.testingAgentService = testingAgentService;
        this.codeReviewAgentService = codeReviewAgentService;
        this.devOpsAgentService = devOpsAgentService;
        this.artifacts = artifacts;
    }

    @Transactional
    public void markRunning(UUID projectId, UUID workflowId, UserPrincipal userPrincipal, TaskStage stage) {
        WorkflowTask task = findTask(workflowId, stage);
        if (task.getStatus() == TaskStatus.WAITING) {
            workflowTaskService.updateTaskStatus(projectId, workflowId, task.getId(), TaskStatus.RUNNING, userPrincipal);
        }
    }

    private WorkflowTask findTask(UUID workflowId, TaskStage stage) {
        var task = workflowTaskRepository.findByWorkflowRunIdAndStage(workflowId, stage)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found for workflow stage: " + stage));
        var run = task.getWorkflowRun();
        if (run.getMode() == WorkflowMode.STUDIO || run.getStatus() == WorkflowStatus.CANCELLED
                || run.getStatus() == WorkflowStatus.FAILED || task.getStatus() == TaskStatus.CANCELLED
                || task.getStatus() == TaskStatus.FAILED) {
            throw new IllegalStateException("Workflow is not executable.");
        }
        return task;
    }

    @Transactional(noRollbackFor = RuntimeException.class)
    public void executeStage(
            UUID projectId,
            UUID workflowId,
            UserPrincipal userPrincipal,
            TaskStage stage
    ) {
        WorkflowTask task = findTask(workflowId, stage);

        if (task.getStatus() == TaskStatus.COMPLETED || task.getStatus() == TaskStatus.DEFERRED) {
            return;
        }

        try {
            if (task.getStatus() == TaskStatus.WAITING) {
                workflowTaskService.updateTaskStatus(
                        projectId, workflowId, task.getId(),
                        TaskStatus.RUNNING, userPrincipal
                );
                task.setStatus(TaskStatus.RUNNING);
            }

            if (task.getWorkflowRun().getMode() == WorkflowMode.FRONTEND_FIRST) {
                artifacts.generateWebsite(task);
            } else {
                String report = artifacts.savedReport(task).orElseGet(() -> agentFor(stage).apply(task));
                artifacts.generate(task, report);
            }
            var outcome = task.canDefer() ? TaskStatus.DEFERRED : TaskStatus.COMPLETED;
            workflowTaskService.updateTaskStatus(projectId, workflowId, task.getId(), outcome, userPrincipal);
            task.setStatus(outcome);
        } catch (RuntimeException exception) {
            if (task.getStatus() == TaskStatus.RUNNING) {
                workflowTaskService.updateTaskStatus(
                        projectId, workflowId, task.getId(),
                        TaskStatus.FAILED, userPrincipal
                );
                task.setStatus(TaskStatus.FAILED);
            }
            throw exception;
        }
    }

    @Transactional(noRollbackFor = RuntimeException.class)
    public String executeStudioAgent(UUID workflowId, TaskStage stage, String context, String generatedSource) {
        WorkflowTask task=workflowTaskRepository.findByWorkflowRunIdAndStage(workflowId,stage)
                .orElseThrow(() -> new ResourceNotFoundException("Task not found for workflow stage: "+stage));
        if(task.getWorkflowRun().getMode()!=WorkflowMode.STUDIO
                || task.getWorkflowRun().getStatus()!=WorkflowStatus.RUNNING
                || task.getStatus()!=TaskStatus.RUNNING)
            throw new IllegalStateException("Studio workflow stage is not executable.");
        return switch(stage) {
            case REQUIREMENT -> requirementAgentService.executeForStudio(task,context);
            case ARCHITECTURE -> architectureAgentService.executeForStudio(task,context);
            case FRONTEND -> frontendAgentService.executeForStudio(task,context);
            case BACKEND -> backendAgentService.executeForStudio(task,context);
            case DATABASE -> databaseAgentService.executeForStudio(task,context);
            case TESTING -> testingAgentService.executeForStudio(task,context);
            case CODE_REVIEW -> codeReviewAgentService.executeForStudio(task,context,generatedSource);
            case DEVOPS -> devOpsAgentService.executeForStudio(task,context);
        };
    }

    com.fasterxml.jackson.databind.node.ObjectNode websiteReport(WorkflowTask task,String input) {
        return switch(task.getStage()) {
            case REQUIREMENT -> requirementAgentService.website(task,input);
            case ARCHITECTURE -> architectureAgentService.website(task,input);
            case CODE_REVIEW -> codeReviewAgentService.website(task,input);
            default -> throw new IllegalArgumentException("Not a website analysis task.");
        };
    }

    java.util.Map<String,String> websiteSource(WorkflowTask task,String brief) {
        return frontendAgentService.website(task,brief,artifacts);
    }

    java.util.Map<String,String> reviewedWebsite(WorkflowTask task,String brief) {
        return frontendAgentService.reviewedWebsite(task,brief,artifacts);
    }

    WebsitePreview validateCandidate(java.util.Map<String,String> files) {
        return FrontendWebsite.buildIsolated(files,artifacts.websiteTooling(),null);
    }

    WebsitePreview testWebsite(WorkflowTask task,java.util.Map<String,String> files,String criteria) {
        return testingAgentService.website(task,files,artifacts.websiteTooling(),criteria);
    }

    byte[] packageWebsite(WorkflowTask task,com.fasterxml.jackson.databind.JsonNode files,
            AgentArtifact.Source manifest,AgentArtifact.Tests tests) throws java.io.IOException {
        return devOpsAgentService.packageWebsite(task,files,manifest,tests);
    }

    private Function<WorkflowTask, String> agentFor(TaskStage stage) {
        return switch (stage) {
            case REQUIREMENT -> requirementAgentService::execute;
            case ARCHITECTURE -> architectureAgentService::execute;
            case FRONTEND -> frontendAgentService::execute;
            case BACKEND -> backendAgentService::execute;
            case DATABASE -> databaseAgentService::execute;
            case TESTING -> testingAgentService::execute;
            case CODE_REVIEW -> codeReviewAgentService::execute;
            case DEVOPS -> devOpsAgentService::execute;
        };
    }
}
