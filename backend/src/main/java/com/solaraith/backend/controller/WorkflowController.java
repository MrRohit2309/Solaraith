package com.solaraith.backend.controller;

import com.solaraith.backend.dto.WorkflowResponse;
import com.solaraith.backend.entity.WorkflowStatus;
import com.solaraith.backend.security.UserPrincipal;
import com.solaraith.backend.service.WorkflowService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/projects/{projectId}/workflows")
public class WorkflowController {

    private final WorkflowService workflowService;

    public WorkflowController(WorkflowService workflowService) {
        this.workflowService = workflowService;
    }

    @PostMapping
    public ResponseEntity<WorkflowResponse> createWorkflow(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal UserPrincipal userPrincipal
    ) {
        WorkflowResponse response = workflowService.createWorkflow(
                projectId,
                userPrincipal
        );

        return ResponseEntity
                .status(HttpStatus.CREATED)
                .body(response);
    }

    @GetMapping
    public ResponseEntity<List<WorkflowResponse>> getWorkflows(
            @PathVariable UUID projectId,
            @AuthenticationPrincipal UserPrincipal userPrincipal
    ) {
        List<WorkflowResponse> workflows = workflowService.getWorkflows(
                projectId,
                userPrincipal
        );

        return ResponseEntity.ok(workflows);
    }

    @GetMapping("/{workflowId}")
    public ResponseEntity<WorkflowResponse> getWorkflowById(
            @PathVariable UUID projectId,
            @PathVariable UUID workflowId,
            @AuthenticationPrincipal UserPrincipal userPrincipal
    ) {
        WorkflowResponse response = workflowService.getWorkflowById(
                projectId,
                workflowId,
                userPrincipal
        );

        return ResponseEntity.ok(response);
    }

    @PutMapping("/{workflowId}/status")
    public ResponseEntity<WorkflowResponse> updateWorkflowStatus(
            @PathVariable UUID projectId,
            @PathVariable UUID workflowId,
            @RequestParam WorkflowStatus status,
            @AuthenticationPrincipal UserPrincipal userPrincipal
    ) {
        WorkflowResponse response = workflowService.updateWorkflowStatus(
                projectId,
                workflowId,
                status,
                userPrincipal
        );

        return ResponseEntity.ok(response);
    }
}
