package com.solaraith.backend.service;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.solaraith.backend.dto.WorkflowTaskResponse;
import com.solaraith.backend.entity.Project;
import com.solaraith.backend.entity.TaskStatus;
import com.solaraith.backend.entity.TaskStage;
import com.solaraith.backend.entity.WorkflowMode;
import com.solaraith.backend.entity.WorkflowRun;
import com.solaraith.backend.entity.WorkflowStatus;
import com.solaraith.backend.entity.WorkflowTask;
import com.solaraith.backend.repository.AgentLogRepository;
import com.solaraith.backend.exception.DuplicateResourceException;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.repository.ProjectRepository;
import com.solaraith.backend.repository.WorkflowRunRepository;
import com.solaraith.backend.repository.WorkflowTaskRepository;
import com.solaraith.backend.security.UserPrincipal;

@Service
public class WorkflowTaskServiceImpl implements WorkflowTaskService {

    private final ProjectRepository projectRepository;
    private final WorkflowRunRepository workflowRunRepository;
    private final WorkflowTaskRepository workflowTaskRepository;
    private final AgentLogRepository agentLogRepository;

    public WorkflowTaskServiceImpl(
            ProjectRepository projectRepository,
            WorkflowRunRepository workflowRunRepository,
            WorkflowTaskRepository workflowTaskRepository,
            AgentLogRepository agentLogRepository
    ) {
        this.projectRepository = projectRepository;
        this.workflowRunRepository = workflowRunRepository;
        this.workflowTaskRepository = workflowTaskRepository;
        this.agentLogRepository = agentLogRepository;
    }

    @Override
    @Transactional(readOnly = true)
    public List<WorkflowTaskResponse> getWorkflowTasks(
            UUID projectId,
            UUID workflowId,
            UserPrincipal userPrincipal
    ) {
        /*
         * First verify that the authenticated user owns
         * the requested project.
         */
        Project project = projectRepository.findByIdAndUserId(
                        projectId,
                        userPrincipal.getId()
                )
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project not found with id: " + projectId
                ));

        /*
         * Then find the workflow.
         */
        WorkflowRun workflowRun = workflowRunRepository.findById(workflowId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Workflow not found with id: " + workflowId
                ));

        /*
         * Prevent accessing a workflow belonging to
         * another project.
         */
        if (!workflowRun.getProject().getId().equals(project.getId())) {
            throw new ResourceNotFoundException(
                    "Workflow not found with id: " + workflowId
            );
        }

        /*
         * Load tasks using the existing repository method.
         */
        return workflowTaskRepository
                .findByWorkflowRunId(workflowId)
                .stream()
                .map(this::toResponse)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional
    public WorkflowTaskResponse updateTaskStatus(
            UUID projectId,
            UUID workflowId,
            UUID taskId,
            TaskStatus status,
            UserPrincipal userPrincipal
    ) {
        Project project = projectRepository.findByIdAndUserId(
                        projectId,
                        userPrincipal.getId()
                )
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project not found with id: " + projectId
                ));

        WorkflowRun workflowRun = workflowRunRepository.findById(workflowId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Workflow not found with id: " + workflowId
                ));

        if (!workflowRun.getProject().getId().equals(project.getId())) {
            throw new ResourceNotFoundException(
                    "Workflow not found with id: " + workflowId
            );
        }

        if (workflowRun.getMode() == WorkflowMode.STUDIO ||
                !WorkflowStatus.RUNNING.name().equals(workflowRunRepository.lockCurrentStatus(workflowId))) {
            throw new DuplicateResourceException("Workflow is not running or is reserved for Studio.");
        }
        WorkflowTask task = workflowTaskRepository.findById(taskId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Task not found with id: " + taskId
                ));

        if (!task.getWorkflowRun().getId().equals(workflowRun.getId())) {
            throw new ResourceNotFoundException(
                    "Task not found with id: " + taskId
            );
        }

        validateStatusTransition(task.getStatus(), status);
        if (status == TaskStatus.DEFERRED && !task.canDefer()
                || status == TaskStatus.COMPLETED && task.canDefer()) {
            throw new DuplicateResourceException("Outcome does not match the scope of this stage.");
        }

        task.setStatus(status);
        WorkflowTask savedTask = workflowTaskRepository.save(task);

        synchronizeWorkflowStatus(workflowRun);

        return toResponse(savedTask);
    }

    private WorkflowTaskResponse toResponse(WorkflowTask task) {
        String failureReason = agentLogRepository
                .findFirstByWorkflowTaskIdAndFailureCategoryIsNotNullOrderByTimestampDesc(task.getId())
                .map(log -> log.getMessage())
                .orElse(null);
        return WorkflowTaskResponse.fromEntity(task, failureReason);
    }

    private void validateStatusTransition(
            TaskStatus currentStatus,
            TaskStatus requestedStatus
    ) {
        if (currentStatus == null || requestedStatus == null) {
            throw new DuplicateResourceException(
                    "Task status transition is invalid"
            );
        }

        boolean validTransition =
                (currentStatus == TaskStatus.WAITING
                        && requestedStatus == TaskStatus.RUNNING)
                        || (currentStatus == TaskStatus.RUNNING
                        && (requestedStatus == TaskStatus.COMPLETED
                        || requestedStatus == TaskStatus.DEFERRED
                        || requestedStatus == TaskStatus.FAILED));

        if (!validTransition) {
            throw new DuplicateResourceException(
                    "Task cannot transition from "
                            + currentStatus
                            + " to "
                            + requestedStatus
            );
        }
    }

    private void synchronizeWorkflowStatus(WorkflowRun workflowRun) {
        List<WorkflowTask> tasks = workflowTaskRepository
                .findByWorkflowRunId(workflowRun.getId());

        WorkflowStatus outcome = aggregate(workflowRun, tasks);
        if (outcome != workflowRun.getStatus()) {
            workflowRun.setStatus(outcome);
            workflowRunRepository.save(workflowRun);
        }
    }

    static WorkflowStatus aggregate(WorkflowRun run, List<WorkflowTask> tasks) {
        if (run.getStatus() != WorkflowStatus.RUNNING) return run.getStatus();
        if (tasks.stream().anyMatch(t -> t.getStatus() == TaskStatus.CANCELLED)) return WorkflowStatus.CANCELLED;
        if (tasks.stream().anyMatch(t -> t.getStatus() == TaskStatus.FAILED)) return WorkflowStatus.FAILED;
        var seen = java.util.EnumSet.noneOf(TaskStage.class);
        for (WorkflowTask task : tasks) {
            if (task.getWorkflowRun() == null || run.getId() == null
                    || !run.getId().equals(task.getWorkflowRun().getId())
                    || task.getStage() == null || !seen.add(task.getStage()))
                return WorkflowStatus.RUNNING;
            if (task.getStatus() == TaskStatus.DEFERRED && task.canDefer()
                    && task.getOutcomeReason() == WorkflowTask.OutcomeReason.BROWSER_ONLY) continue;
            if (task.getStatus() != TaskStatus.COMPLETED) return WorkflowStatus.RUNNING;
        }
        return seen.size() == TaskStage.values().length ? WorkflowStatus.COMPLETED : WorkflowStatus.RUNNING;
    }
}
