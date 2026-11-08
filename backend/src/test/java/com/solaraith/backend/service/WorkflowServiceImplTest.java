package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Collections;
import java.util.Optional;
import java.util.UUID;

import com.solaraith.backend.dto.WorkflowStartResponse;
import com.solaraith.backend.entity.Project;
import com.solaraith.backend.entity.TaskStage;
import com.solaraith.backend.entity.TaskStatus;
import com.solaraith.backend.entity.WorkflowRun;
import com.solaraith.backend.entity.WorkflowStatus;
import com.solaraith.backend.entity.WorkflowTask;
import com.solaraith.backend.exception.DuplicateResourceException;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.repository.ProjectRepository;
import com.solaraith.backend.repository.WorkflowRunRepository;
import com.solaraith.backend.repository.WorkflowTaskRepository;
import com.solaraith.backend.security.UserPrincipal;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class WorkflowServiceImplTest {

    private final UUID userId = UUID.randomUUID();
    private final UUID projectId = UUID.randomUUID();
    private final UUID workflowId = UUID.randomUUID();
    private final UserPrincipal userPrincipal = new UserPrincipal(
            userId,
            "owner",
            "owner@example.com",
            "password",
            Collections.emptyList()
    );

    @Mock
    private WorkflowRunRepository workflowRunRepository;

    @Mock
    private WorkflowTaskRepository workflowTaskRepository;

    @Mock
    private ProjectRepository projectRepository;

    @Mock private WorkflowTaskService workflowTaskService;
    @Mock private WorkflowExecutionService workflowExecutionService;

    private Project project;
    private WorkflowRun workflowRun;
    private WorkflowTask requirementTask;

    @BeforeEach
    void setUp() {
        project = new Project();
        project.setId(projectId);

        workflowRun = new WorkflowRun();
        workflowRun.setId(workflowId);
        workflowRun.setProject(project);
        workflowRun.setStatus(WorkflowStatus.PENDING);

        requirementTask = new WorkflowTask();
        requirementTask.setId(UUID.randomUUID());
        requirementTask.setWorkflowRun(workflowRun);
        requirementTask.setStage(TaskStage.REQUIREMENT);
        requirementTask.setStatus(TaskStatus.WAITING);
    }

    @Test
    void startWorkflowReturnsAfterSchedulingExecution() {
        stubOwnedWorkflow();
        when(workflowTaskRepository.findByWorkflowRunIdAndStage(
                workflowId,
                TaskStage.REQUIREMENT
        )).thenReturn(Optional.of(requirementTask));
        when(workflowRunRepository.save(workflowRun)).thenReturn(workflowRun);
        when(workflowTaskRepository.save(requirementTask))
                .thenReturn(requirementTask);
        WorkflowStartResponse response = service().startWorkflow(
                projectId,
                workflowId,
                userPrincipal
        );

        assertEquals(WorkflowStatus.RUNNING, workflowRun.getStatus());
        assertEquals(TaskStatus.RUNNING, requirementTask.getStatus());
        assertEquals(WorkflowStatus.RUNNING, response.getWorkflow().getStatus());
        assertEquals(TaskStatus.RUNNING.name(),
                response.getFirstTask().getStatus());
        verify(workflowExecutionService).executeWorkflow(
                projectId, workflowId, userPrincipal
        );
    }

    @Test
    void startWorkflowRejectsAlreadyRunningWorkflow() {
        workflowRun.setStatus(WorkflowStatus.RUNNING);
        stubOwnedWorkflow();

        assertThrows(
                DuplicateResourceException.class,
                () -> service().startWorkflow(
                        projectId,
                        workflowId,
                        userPrincipal
                )
        );
    }

    @Test
    void startWorkflowRejectsCompletedWorkflow() {
        workflowRun.setStatus(WorkflowStatus.COMPLETED);
        stubOwnedWorkflow();

        assertThrows(
                DuplicateResourceException.class,
                () -> service().startWorkflow(
                        projectId,
                        workflowId,
                        userPrincipal
                )
        );
    }

    @Test
    void startWorkflowRejectsFailedWorkflow() {
        workflowRun.setStatus(WorkflowStatus.FAILED);
        stubOwnedWorkflow();

        assertThrows(
                DuplicateResourceException.class,
                () -> service().startWorkflow(
                        projectId,
                        workflowId,
                        userPrincipal
                )
        );
    }

    @Test
    void startWorkflowRejectsNonWaitingRequirementTask() {
        requirementTask.setStatus(TaskStatus.COMPLETED);
        stubOwnedWorkflow();
        when(workflowTaskRepository.findByWorkflowRunIdAndStage(
                workflowId,
                TaskStage.REQUIREMENT
        )).thenReturn(Optional.of(requirementTask));

        assertThrows(
                DuplicateResourceException.class,
                () -> service().startWorkflow(
                        projectId,
                        workflowId,
                        userPrincipal
                )
        );
    }

    @Test
    void startWorkflowRejectsProjectNotOwnedByUser() {
        when(projectRepository.findByIdAndUserId(projectId, userId))
                .thenReturn(Optional.empty());

        assertThrows(
                ResourceNotFoundException.class,
                () -> service().startWorkflow(
                        projectId,
                        workflowId,
                        userPrincipal
                )
        );
    }

    @Test
    void startWorkflowRejectsWorkflowFromAnotherProject() {
        Project anotherProject = new Project();
        anotherProject.setId(UUID.randomUUID());
        workflowRun.setProject(anotherProject);
        stubOwnedWorkflow();

        assertThrows(
                ResourceNotFoundException.class,
                () -> service().startWorkflow(
                        projectId,
                        workflowId,
                        userPrincipal
                )
        );
    }

    @Test
    void startWorkflowRejectsInvalidWorkflowId() {
        when(projectRepository.findByIdAndUserId(projectId, userId))
                .thenReturn(Optional.of(project));
        when(workflowRunRepository.findById(workflowId))
                .thenReturn(Optional.empty());

        assertThrows(
                ResourceNotFoundException.class,
                () -> service().startWorkflow(
                        projectId,
                        workflowId,
                        userPrincipal
                )
        );
    }

    private void stubOwnedWorkflow() {
        when(projectRepository.findByIdAndUserId(projectId, userId))
                .thenReturn(Optional.of(project));
        when(workflowRunRepository.findById(workflowId))
                .thenReturn(Optional.of(workflowRun));
    }

    private WorkflowServiceImpl service() {
        return new WorkflowServiceImpl(
                workflowRunRepository, workflowTaskRepository, projectRepository,
                workflowTaskService, workflowExecutionService
        );
    }
}
