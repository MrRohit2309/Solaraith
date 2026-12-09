package com.solaraith.backend.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.solaraith.backend.entity.AgentLog;
import com.solaraith.backend.entity.LogLevel;
import com.solaraith.backend.entity.TaskStage;
import com.solaraith.backend.entity.TaskStatus;
import com.solaraith.backend.entity.WorkflowTask;
import com.solaraith.backend.repository.AgentLogRepository;
import com.solaraith.backend.repository.WorkflowTaskRepository;

@Service
public class BackendAgentService {

    private static final String ARCHITECTURE_OUTPUT_PREFIX =
            "Architecture proposal output:\n";
    private static final String FRONTEND_OUTPUT_PREFIX =
            "Frontend implementation specification output:\n";
    private static final String OUTPUT_PREFIX =
            "Backend implementation plan output:\n";

    private final AiService aiService;
    private final AgentLogRepository agentLogRepository;
    private final WorkflowTaskRepository workflowTaskRepository;

    public BackendAgentService(
            AiService aiService,
            AgentLogRepository agentLogRepository,
            WorkflowTaskRepository workflowTaskRepository
    ) {
        this.aiService = aiService;
        this.agentLogRepository = agentLogRepository;
        this.workflowTaskRepository = workflowTaskRepository;
    }

    /**
     * Executes only a running BACKEND task. Task transitions remain owned by
     * WorkflowTaskService so this service cannot bypass validation.
     */
    public String execute(WorkflowTask task) {
        return execute(task, task == null || task.getWorkflowRun() == null
                || task.getWorkflowRun().getProject() == null ? null : task.getWorkflowRun().getProject().getDescription());
    }

    String executeForStudio(WorkflowTask task, String context) {
        return execute(task, context);
    }

    private String execute(WorkflowTask task, String description) {
        validateTask(task);

        if (description == null || description.isBlank()) {
            logError(task, "Project context must not be blank");
            throw new IllegalArgumentException(
                    "Project context must not be blank"
            );
        }

        try {
            String architecture = findOutput(
                    task,
                    TaskStage.ARCHITECTURE,
                    ARCHITECTURE_OUTPUT_PREFIX,
                    "Architecture"
            );
            String frontend = findOutput(
                    task,
                    TaskStage.FRONTEND,
                    FRONTEND_OUTPUT_PREFIX,
                    "Frontend"
            );
            String output = aiService.generate(
                    buildPrompt(description, architecture, frontend), GenerationCapability.BACKEND);
            if (output == null || output.isBlank()) {
                throw new IllegalStateException(
                        "AI provider returned blank backend output"
                );
            }
            agentLogRepository.save(new AgentLog(
                    null,
                    task,
                    LogLevel.INFO,
                    OUTPUT_PREFIX + output
            ));
            return output;
        } catch (RuntimeException exception) {
            logError(task, "Backend implementation plan failed: "
                    + exception.getMessage());
            throw exception;
        }
    }

    private void validateTask(WorkflowTask task) {
        if (task == null
                || task.getWorkflowRun() == null
                || task.getWorkflowRun().getProject() == null
                || task.getWorkflowRun().getId() == null) {
            throw new IllegalArgumentException(
                    "Backend task context must not be null"
            );
        }
        if (task.getStage() != TaskStage.BACKEND) {
            throw new IllegalArgumentException(
                    "Task must belong to the BACKEND stage"
            );
        }
        if (task.getStatus() != TaskStatus.RUNNING) {
            throw new IllegalStateException(
                    "Backend task must be RUNNING before execution"
            );
        }
    }

    private String findOutput(
            WorkflowTask backendTask,
            TaskStage stage,
            String prefix,
            String agentName
    ) {
        WorkflowTask sourceTask = workflowTaskRepository
                .findByWorkflowRunIdAndStage(
                        backendTask.getWorkflowRun().getId(),
                        stage
                )
                .orElseThrow(() -> new IllegalArgumentException(
                        agentName + " task output is required"
                ));
        if (sourceTask.getStatus() != TaskStatus.COMPLETED) {
            throw new IllegalArgumentException(
                    agentName + " task must be completed"
            );
        }

        List<AgentLog> logs = agentLogRepository
                .findByWorkflowTaskIdOrderByTimestampAsc(sourceTask.getId());

        return logs.stream()
                .filter(log -> log.getLevel() == LogLevel.INFO)
                .map(AgentLog::getMessage)
                .filter(message -> message != null
                        && message.startsWith(prefix))
                .map(message -> message.substring(prefix.length()))
                .filter(output -> !output.isBlank())
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException(
                        agentName + " task output is required"
                ));
    }

    private void logError(WorkflowTask task, String message) {
        agentLogRepository.save(new AgentLog(
                null,
                task,
                LogLevel.ERROR,
                message
        ));
    }

    private String buildPrompt(
            String description,
            String architecture,
            String frontend
    ) {
        return """
                Produce a structured backend implementation plan. Use only
                the supplied project description, Architecture Agent output,
                and Frontend Agent output. Remain consistent with both agent
                outputs. Do not invent project-specific facts. Clearly label
                assumptions and open questions. Produce implementation-oriented
                backend guidance. Do not generate unsupported project-specific
                APIs or database tables. Do not contradict the supplied
                architecture.

                Use exactly these sections:
                1. Backend Architecture / Overall Design
                2. Service Layer Design
                3. Controller / API Design
                4. Endpoint Responsibilities
                5. Request / Response Models
                6. Business Logic
                7. Validation Rules
                8. Authentication / Authorization
                9. Database / Persistence Integration
                10. Error Handling
                11. API Security Considerations
                12. External / Internal Integrations
                13. Transaction Management
                14. Testing Strategy
                15. Technology / Implementation Recommendations
                16. Assumptions / Open Questions

                Supplied project description:
                %s

                Architecture Agent output:
                %s

                Frontend Agent output:
                %s
                """.formatted(description, architecture, frontend);
    }
}
