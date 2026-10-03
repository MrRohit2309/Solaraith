package com.solaraith.backend.service;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.solaraith.backend.dto.WorkflowResponse;
import com.solaraith.backend.entity.Project;
import com.solaraith.backend.entity.TaskStage;
import com.solaraith.backend.entity.WorkflowRun;
import com.solaraith.backend.entity.WorkflowStatus;
import com.solaraith.backend.entity.WorkflowTask;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.repository.ProjectRepository;
import com.solaraith.backend.repository.WorkflowRunRepository;
import com.solaraith.backend.security.UserPrincipal;

@Service
public class WorkflowServiceImpl implements WorkflowService {

    private final WorkflowRunRepository workflowRunRepository;
    private final ProjectRepository projectRepository;

    public WorkflowServiceImpl(
            WorkflowRunRepository workflowRunRepository,
            ProjectRepository projectRepository
    ) {
        this.workflowRunRepository = workflowRunRepository;
        this.projectRepository = projectRepository;
    }

    @Override
    @Transactional
    public WorkflowResponse createWorkflow(
            UUID projectId,
            UserPrincipal userPrincipal
    ) {
        Project project = getOwnedProject(projectId, userPrincipal);

        WorkflowRun workflowRun = new WorkflowRun(project);

        /*
         * Create one task for every engineering stage.
         *
         * Every task starts in WAITING state.
         */
        for (TaskStage stage : TaskStage.values()) {
            WorkflowTask task = new WorkflowTask(workflowRun, stage);
            workflowRun.getTasks().add(task);
        }

        WorkflowRun saved = workflowRunRepository.save(workflowRun);

        return WorkflowResponse.fromEntity(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<WorkflowResponse> getWorkflows(
            UUID projectId,
            UserPrincipal userPrincipal
    ) {
        getOwnedProject(projectId, userPrincipal);

        return workflowRunRepository.findByProjectId(projectId)
                .stream()
                .map(WorkflowResponse::fromEntity)
                .collect(Collectors.toList());
    }

    @Override
    @Transactional(readOnly = true)
    public WorkflowResponse getWorkflowById(
            UUID projectId,
            UUID workflowId,
            UserPrincipal userPrincipal
    ) {
        getOwnedProject(projectId, userPrincipal);

        WorkflowRun workflowRun = workflowRunRepository.findById(workflowId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Workflow not found with id: " + workflowId
                ));

        if (!workflowRun.getProject().getId().equals(projectId)) {
            throw new ResourceNotFoundException(
                    "Workflow not found with id: " + workflowId
            );
        }

        return WorkflowResponse.fromEntity(workflowRun);
    }

    @Override
    @Transactional
    public WorkflowResponse updateWorkflowStatus(
            UUID projectId,
            UUID workflowId,
            WorkflowStatus status,
            UserPrincipal userPrincipal
    ) {
        getOwnedProject(projectId, userPrincipal);

        WorkflowRun workflowRun = workflowRunRepository.findById(workflowId)
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Workflow not found with id: " + workflowId
                ));

        if (!workflowRun.getProject().getId().equals(projectId)) {
            throw new ResourceNotFoundException(
                    "Workflow not found with id: " + workflowId
            );
        }

        if (status == null) {
            throw new IllegalArgumentException(
                    "Workflow status must not be null"
            );
        }

        workflowRun.setStatus(status);

        WorkflowRun updated = workflowRunRepository.save(workflowRun);

        return WorkflowResponse.fromEntity(updated);
    }

    private Project getOwnedProject(
            UUID projectId,
            UserPrincipal userPrincipal
    ) {
        return projectRepository.findByIdAndUserId(
                        projectId,
                        userPrincipal.getId()
                )
                .orElseThrow(() -> new ResourceNotFoundException(
                        "Project not found with id: " + projectId
                ));
    }
}