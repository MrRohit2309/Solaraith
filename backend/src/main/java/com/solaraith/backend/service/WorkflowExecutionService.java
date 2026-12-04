package com.solaraith.backend.service;

import java.util.UUID;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.solaraith.backend.entity.TaskStage;
import com.solaraith.backend.security.UserPrincipal;

@Service
public class WorkflowExecutionService {

    private final WorkflowStageExecutionService workflowStageExecutionService;
    private final RemoteGenerationLimits remoteLimits;

    public WorkflowExecutionService(
            WorkflowStageExecutionService workflowStageExecutionService,
            RemoteGenerationLimits remoteLimits
    ) {
        this.workflowStageExecutionService = workflowStageExecutionService;
        this.remoteLimits = remoteLimits;
    }

    @Async("workflowTaskExecutor")
    public void executeWorkflow(
            UUID projectId,
            UUID workflowId,
            UserPrincipal userPrincipal
    ) {
        remoteLimits.withinWorkflow(projectId, workflowId, () -> executeStages(projectId, workflowId, userPrincipal));
    }

    private void executeStages(UUID projectId, UUID workflowId, UserPrincipal userPrincipal) {
        for (TaskStage stage : TaskStage.values()) {
            workflowStageExecutionService.markRunning(projectId, workflowId, userPrincipal, stage);
            workflowStageExecutionService.executeStage(
                    projectId, workflowId, userPrincipal, stage
            );
        }
    }
}
