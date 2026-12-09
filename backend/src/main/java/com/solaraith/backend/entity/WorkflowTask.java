package com.solaraith.backend.entity;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "workflow_tasks")
public class WorkflowTask {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "workflow_run_id", nullable = false)
    private WorkflowRun workflowRun;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private TaskStage stage;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private TaskStatus status = TaskStatus.WAITING;

    public enum OutcomeReason {
        BROWSER_ONLY, DEPLOYMENT_DEFERRED, CANCELLED_BY_USER, STAGE_FAILED
    }

    @Enumerated(EnumType.STRING)
    @Column(name = "outcome_reason", length = 40)
    private OutcomeReason outcomeReason;

    public OutcomeReason getOutcomeReason() { return outcomeReason; }

    public boolean canDefer() {
        return (stage == TaskStage.BACKEND || stage == TaskStage.DATABASE)
                && workflowRun != null && (workflowRun.getMode() == WorkflowMode.FRONTEND_FIRST
                || workflowRun.getMode() == WorkflowMode.STUDIO);
    }

    @OneToMany(mappedBy = "workflowTask", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("timestamp ASC")
    private List<AgentLog> agentLogs = new ArrayList<>();

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public WorkflowTask() {
    }

    public WorkflowTask(WorkflowRun workflowRun, TaskStage stage) {
        this.workflowRun = workflowRun;
        this.stage = stage;
        this.status = TaskStatus.WAITING;
    }

    @PrePersist
    protected void onCreate() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = LocalDateTime.now();
        if (this.status == null) {
            this.status = TaskStatus.WAITING;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }

    // Getters and Setters

    public UUID getId() {
        return id;
    }

    public void setId(UUID id) {
        this.id = id;
    }

    public WorkflowRun getWorkflowRun() {
        return workflowRun;
    }

    public void setWorkflowRun(WorkflowRun workflowRun) {
        this.workflowRun = workflowRun;
    }

    public TaskStage getStage() {
        return stage;
    }

    public void setStage(TaskStage stage) {
        this.stage = stage;
    }

    public TaskStatus getStatus() {
        return status;
    }

    public void setStatus(TaskStatus status) {
        if (status == TaskStatus.DEFERRED && !canDefer()) {
            throw new IllegalArgumentException("Only browser-only backend and database work can be deferred.");
        }
        this.status = status;
        outcomeReason = switch (status) {
            case DEFERRED -> OutcomeReason.BROWSER_ONLY;
            case CANCELLED -> OutcomeReason.CANCELLED_BY_USER;
            case FAILED -> OutcomeReason.STAGE_FAILED;
            case COMPLETED -> stage == TaskStage.DEVOPS ? OutcomeReason.DEPLOYMENT_DEFERRED : null;
            default -> null;
        };
    }

    public List<AgentLog> getAgentLogs() {
        return agentLogs;
    }

    public void setAgentLogs(List<AgentLog> agentLogs) {
        this.agentLogs = agentLogs;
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
