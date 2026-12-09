package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;

import com.solaraith.backend.entity.*;
import org.junit.jupiter.api.Test;

class AgentTaskPrerequisitesTest {
    @Test void onlyStudioConsumersMayUseBrowserDeferredBackendOrDatabaseReports() {
        var studioRun=new WorkflowRun(new Project(),WorkflowMode.STUDIO);
        var consumer=new WorkflowTask(studioRun,TaskStage.TESTING);
        var backend=new WorkflowTask(studioRun,TaskStage.BACKEND);
        backend.setStatus(TaskStatus.DEFERRED);

        assertDoesNotThrow(()->AgentTaskPrerequisites.requireAvailable(
                consumer,backend,TaskStage.BACKEND,"Backend"));
        assertThrows(IllegalArgumentException.class,()->AgentTaskPrerequisites.requireAvailable(
                consumer,backend,TaskStage.FRONTEND,"Frontend"));
        var legacyConsumer=new WorkflowTask(new WorkflowRun(new Project(),WorkflowMode.FULL_STACK),TaskStage.TESTING);
        assertThrows(IllegalArgumentException.class,()->AgentTaskPrerequisites.requireAvailable(
                legacyConsumer,backend,TaskStage.BACKEND,"Backend"));
    }
}
