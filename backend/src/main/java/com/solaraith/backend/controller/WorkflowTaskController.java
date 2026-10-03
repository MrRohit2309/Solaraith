package com.solaraith.backend.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.solaraith.backend.dto.WorkflowTaskResponse;
import com.solaraith.backend.security.UserPrincipal;
import com.solaraith.backend.service.WorkflowTaskService;

@RestController
@RequestMapping("/projects/{projectId}/workflows/{workflowId}/tasks")
public class WorkflowTaskController {

    private final WorkflowTaskService workflowTaskService;

    public WorkflowTaskController(
            WorkflowTaskService workflowTaskService
    ) {
        this.workflowTaskService = workflowTaskService;
    }

    @GetMapping
    public ResponseEntity<List<WorkflowTaskResponse>> getWorkflowTasks(
            @PathVariable UUID projectId,
            @PathVariable UUID workflowId,
            @AuthenticationPrincipal UserPrincipal userPrincipal
    ) {
        List<WorkflowTaskResponse> tasks =
                workflowTaskService.getWorkflowTasks(
                        projectId,
                        workflowId,
                        userPrincipal
                );

        return ResponseEntity.ok(tasks);
    }
}