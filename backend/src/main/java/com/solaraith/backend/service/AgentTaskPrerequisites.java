package com.solaraith.backend.service;

import com.solaraith.backend.entity.TaskStage;
import com.solaraith.backend.entity.TaskStatus;
import com.solaraith.backend.entity.WorkflowTask;

final class AgentTaskPrerequisites {
    private AgentTaskPrerequisites() {}

    static void requireAvailable(WorkflowTask consumer, WorkflowTask prerequisite,
            TaskStage stage, String agentName) {
        boolean browserDeferred=consumer.getWorkflowRun().getMode()==com.solaraith.backend.entity.WorkflowMode.STUDIO
                && (stage==TaskStage.BACKEND||stage==TaskStage.DATABASE)
                && prerequisite.getStatus()==TaskStatus.DEFERRED
                && prerequisite.getOutcomeReason()==WorkflowTask.OutcomeReason.BROWSER_ONLY;
        if(prerequisite.getStatus()!=TaskStatus.COMPLETED&&!browserDeferred)
            throw new IllegalArgumentException(agentName+" task must be completed");
    }
}
