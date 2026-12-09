package com.solaraith.backend.dto;

import java.time.LocalDateTime;
import java.util.UUID;

import com.solaraith.backend.entity.WorkflowTask;

public class WorkflowTaskResponse {

    private UUID id;
    private UUID workflowId;
    private String stage;
    private String status;
    private String failureReason;
    private WorkflowTask.OutcomeReason outcomeReason;

    public WorkflowTask.OutcomeReason getOutcomeReason() { return outcomeReason; }
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    public WorkflowTaskResponse() {
    }

    public WorkflowTaskResponse(
            UUID id,
            UUID workflowId,
            String stage,
            String status,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        this(id, workflowId, stage, status, null, createdAt, updatedAt);
    }

    public WorkflowTaskResponse(
            UUID id,
            UUID workflowId,
            String stage,
            String status,
            String failureReason,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        this.id = id;
        this.workflowId = workflowId;
        this.stage = stage;
        this.status = status;
        this.failureReason = failureReason;
        this.createdAt = createdAt;
        this.updatedAt = updatedAt;
    }

    public static WorkflowTaskResponse fromEntity(
            WorkflowTask task
    ) {
        return fromEntity(task, null);
    }

    public static WorkflowTaskResponse fromEntity(
            WorkflowTask task,
            String failureReason
    ) {
        var response = new WorkflowTaskResponse(
                task.getId(),
                task.getWorkflowRun().getId(),
                task.getStage().name(),
                task.getStatus().name(),
                failureReason,
                task.getCreatedAt(),
                task.getUpdatedAt()
        );
        response.outcomeReason = task.getOutcomeReason();
        // Old browser workflows completed documentation tasks. Preserve the recorded
        // status while explaining its scope without rewriting the historical row.
        if (response.outcomeReason == null && task.getStatus() == com.solaraith.backend.entity.TaskStatus.COMPLETED) {
            if (task.canDefer()) response.outcomeReason = WorkflowTask.OutcomeReason.BROWSER_ONLY;
            if (task.getStage() == com.solaraith.backend.entity.TaskStage.DEVOPS)
                response.outcomeReason = WorkflowTask.OutcomeReason.DEPLOYMENT_DEFERRED;
        }
        return response;
    }

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public UUID getWorkflowId() {
        return workflowId;
    }

    public void setWorkflowId(UUID workflowId) {
        this.workflowId = workflowId;
    }

    public String getStage() {
        return stage;
    }

    public void setStage(String stage) {
        this.stage = stage;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }

    public String getFailureReason() {
        return failureReason;
    }

    public void setFailureReason(String failureReason) {
        this.failureReason = failureReason;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public LocalDateTime getUpdatedAt() {
        return updatedAt;
    }

    public void setUpdatedAt(LocalDateTime updatedAt) {
        this.updatedAt = updatedAt;
    }
}