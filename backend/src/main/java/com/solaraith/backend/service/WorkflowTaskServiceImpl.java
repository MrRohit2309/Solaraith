package com.solaraith.backend.service;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.solaraith.backend.dto.WorkflowTaskResponse;
import com.solaraith.backend.entity.Project;
import com.solaraith.backend.entity.WorkflowRun;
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

    public WorkflowTaskServiceImpl(
            ProjectRepository projectRepository,
            WorkflowRunRepository workflowRunRepository,
            WorkflowTaskRepository workflowTaskRepository
    ) {
        this.projectRepository = projectRepository;
        this.workflowRunRepository = workflowRunRepository;
        this.workflowTaskRepository = workflowTaskRepository;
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
                .map(WorkflowTaskResponse::fromEntity)
                .collect(Collectors.toList());
    }
}