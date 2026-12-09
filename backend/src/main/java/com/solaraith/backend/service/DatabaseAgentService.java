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
public class DatabaseAgentService {

    private static final String ARCHITECTURE_OUTPUT_PREFIX =
            "Architecture proposal output:\n";
    private static final String BACKEND_OUTPUT_PREFIX =
            "Backend implementation plan output:\n";
    private static final String OUTPUT_PREFIX =
            "Database design plan output:\n";

    private final AiService aiService;
    private final AgentLogRepository agentLogRepository;
    private final WorkflowTaskRepository workflowTaskRepository;

    public DatabaseAgentService(
            AiService aiService,
            AgentLogRepository agentLogRepository,
            WorkflowTaskRepository workflowTaskRepository
    ) {
        this.aiService = aiService;
        this.agentLogRepository = agentLogRepository;
        this.workflowTaskRepository = workflowTaskRepository;
    }

    /**
     * Executes only a running DATABASE task. Task transitions remain owned by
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
            String backend = findOutput(
                    task,
                    TaskStage.BACKEND,
                    BACKEND_OUTPUT_PREFIX,
                    "Backend"
            );
            String output = aiService.generate(
                    buildPrompt(description, architecture, backend), GenerationCapability.DATABASE);
            if (output == null || output.isBlank()) {
                throw new IllegalStateException(
                        "AI provider returned blank database output"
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
            logError(task, "Database design plan failed: "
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
                    "Database task context must not be null"
            );
        }
        if (task.getStage() != TaskStage.DATABASE) {
            throw new IllegalArgumentException(
                    "Task must belong to the DATABASE stage"
            );
        }
        if (task.getStatus() != TaskStatus.RUNNING) {
            throw new IllegalStateException(
                    "Database task must be RUNNING before execution"
            );
        }
    }

    private String findOutput(
            WorkflowTask databaseTask,
            TaskStage stage,
            String prefix,
            String agentName
    ) {
        WorkflowTask sourceTask = workflowTaskRepository
                .findByWorkflowRunIdAndStage(
                        databaseTask.getWorkflowRun().getId(),
                        stage
                )
                .orElseThrow(() -> new IllegalArgumentException(
                        agentName + " task output is required"
                ));
        AgentTaskPrerequisites.requireAvailable(databaseTask,sourceTask,stage,agentName);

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
            String backend
    ) {
        return """
                Produce a structured database/data-layer design and
                implementation plan. Use only the supplied project
                description, Architecture Agent output, and Backend Agent
                output. Remain consistent with both agent outputs. Do not
                invent project-specific facts. Clearly label assumptions and
                open questions. Produce implementation-oriented database
                guidance. Do not actually execute database changes. Do not
                create unsupported tables/entities. Do not contradict the
                supplied architecture or backend design.

                Use exactly these sections:
                1. Database Architecture / Overall Data Design
                2. Entities / Tables
                3. Entity Responsibilities
                4. Columns and Data Types
                5. Primary Keys
                6. Foreign Keys / Relationships
                7. Indexing Strategy
                8. Constraints and Data Integrity
                9. Normalization Considerations
                10. Query / Access Patterns
                11. Transactional Data Operations
                12. Audit / Timestamp Requirements
                13. Data Validation Rules
                14. Security / Sensitive Data Considerations
                15. Migration / Versioning Strategy
                16. Testing Strategy
                17. Technology / Implementation Recommendations
                18. Assumptions / Open Questions

                Supplied project description:
                %s

                Architecture Agent output:
                %s

                Backend Agent output:
                %s
                """.formatted(description, architecture, backend);
    }
}
