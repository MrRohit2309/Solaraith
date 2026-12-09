package com.solaraith.backend.service;

import com.solaraith.backend.entity.*;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.repository.WorkflowRunRepository;
import com.solaraith.backend.repository.WorkflowTaskRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import java.util.UUID;

@Service
class StudioWorkflowService {
    private final WorkflowRunRepository runs;
    private final WorkflowTaskRepository tasks;

    StudioWorkflowService(WorkflowRunRepository runs, WorkflowTaskRepository tasks) {
        this.runs=runs;
        this.tasks=tasks;
    }

    @Transactional
    WorkflowRun create(Project project, ApplicationBuild build) {
        return create(project, build, WorkflowStatus.RUNNING);
    }

    @Transactional
    WorkflowRun prepare(Project project, ApplicationBuild build) {
        return create(project, build, WorkflowStatus.PENDING);
    }

    private WorkflowRun create(Project project, ApplicationBuild build, WorkflowStatus initialStatus) {
        var run=new WorkflowRun(project,WorkflowMode.STUDIO);
        run.setStatus(initialStatus);
        for(var stage:TaskStage.values()) {
            var task=new WorkflowTask(run,stage);
            run.getTasks().add(task);
        }
        var saved=runs.saveAndFlush(run);
        build.linkWorkflow(saved);
        return saved;
    }

    @Transactional
    void activate(UUID workflowId) {
        var run=locked(workflowId);
        if(run.getStatus()!=WorkflowStatus.PENDING
                || tasks.findByWorkflowRunId(workflowId).stream().anyMatch(task->
                    task.getStatus()!=TaskStatus.WAITING && task.getStatus()!=TaskStatus.COMPLETED))
            throw new IllegalStateException("Prepared Studio workflow is not startable.");
        run.setStatus(WorkflowStatus.RUNNING);
        runs.save(run);
    }

    @Transactional
    void prepareFrontendRecovery(UUID workflowId) {
        var run=locked(workflowId);
        var stages=tasks.findByWorkflowRunId(workflowId);
        if(run.getStatus()!=WorkflowStatus.FAILED || stages.size()!=8
                || stages.stream().map(WorkflowTask::getStage).distinct().count()!=8)
            throw new IllegalStateException("Expected a failed eight-stage workflow.");
        for(var task:stages) {
            var expected=switch(task.getStage()) {
                case REQUIREMENT,ARCHITECTURE -> TaskStatus.COMPLETED;
                case FRONTEND -> TaskStatus.FAILED;
                default -> TaskStatus.WAITING;
            };
            if(task.getStatus()!=expected) throw new IllegalStateException("Recovery requires completed planning and a failed Frontend stage.");
        }
        task(workflowId,TaskStage.FRONTEND).setStatus(TaskStatus.WAITING);
        run.setStatus(WorkflowStatus.PENDING);
        tasks.saveAll(stages);
        runs.save(run);
    }

    @Transactional(readOnly=true)
    boolean planningCompleted(UUID workflowId) {
        return task(workflowId,TaskStage.REQUIREMENT).getStatus()==TaskStatus.COMPLETED
                && task(workflowId,TaskStage.ARCHITECTURE).getStatus()==TaskStatus.COMPLETED;
    }

    @Transactional
    WorkflowTask start(UUID workflowId, TaskStage stage) {
        var run=locked(workflowId);
        var task=task(workflowId,stage);
        if(run.getStatus()!=WorkflowStatus.RUNNING || task.getStatus()!=TaskStatus.WAITING)
            throw new IllegalStateException("Studio workflow stage is not ready.");
        task.setStatus(TaskStatus.RUNNING);
        return tasks.save(task);
    }

    @Transactional
    WorkflowTask defer(UUID workflowId, TaskStage stage) {
        var run=locked(workflowId);
        var task=task(workflowId,stage);
        if(run.getStatus()!=WorkflowStatus.RUNNING || task.getStatus()!=TaskStatus.WAITING || !task.canDefer())
            throw new IllegalStateException("Studio workflow stage cannot be deferred.");
        task.setStatus(TaskStatus.DEFERRED);
        return tasks.save(task);
    }

    @Transactional
    void finishStage(UUID workflowId, TaskStage stage, TaskStatus outcome) {
        var run=locked(workflowId);
        var task=task(workflowId,stage);
        if(run.getStatus()!=WorkflowStatus.RUNNING || task.getStatus()!=TaskStatus.RUNNING
                || outcome!=TaskStatus.COMPLETED && outcome!=TaskStatus.DEFERRED
                || outcome==TaskStatus.DEFERRED && !task.canDefer())
            throw new IllegalStateException("Studio workflow stage outcome is invalid.");
        task.setStatus(outcome);
        tasks.save(task);
    }

    @Transactional
    void finish(UUID workflowId) {
        var run=locked(workflowId);
        var delivery=task(workflowId,TaskStage.DEVOPS);
        if(delivery.getStatus()==TaskStatus.RUNNING) {
            delivery.setStatus(TaskStatus.COMPLETED);
            tasks.save(delivery);
        }
        var stageTasks=tasks.findByWorkflowRunId(workflowId);
        if(WorkflowTaskServiceImpl.aggregate(run,stageTasks)!=WorkflowStatus.COMPLETED)
            throw new IllegalStateException("Studio workflow has incomplete engineering tasks.");
        run.setStatus(WorkflowStatus.COMPLETED);
        runs.save(run);
    }

    @Transactional
    void lockForUpdate(UUID workflowId) {
        locked(workflowId);
    }

    @Transactional
    void fail(UUID workflowId, boolean cancelled) {
        var run=locked(workflowId);
        if(run.getStatus()!=WorkflowStatus.RUNNING
                && !(cancelled && run.getStatus()==WorkflowStatus.PENDING)) return;
        var stageTasks=tasks.findByWorkflowRunId(workflowId);
        for(var task:stageTasks) {
            if(task.getStatus()==TaskStatus.RUNNING) {
                task.setStatus(cancelled?TaskStatus.CANCELLED:TaskStatus.FAILED);
                if(!cancelled) break;
            } else if(cancelled && task.getStatus()==TaskStatus.WAITING) {
                task.setStatus(TaskStatus.CANCELLED);
            }
        }
        tasks.saveAll(stageTasks);
        run.setStatus(cancelled?WorkflowStatus.CANCELLED:WorkflowStatus.FAILED);
        runs.save(run);
    }

    private WorkflowRun locked(UUID id) {
        return runs.findByIdForUpdate(id).orElseThrow(() ->
                new ResourceNotFoundException("Studio workflow is unavailable."));
    }

    private WorkflowTask task(UUID workflowId, TaskStage stage) {
        return tasks.findByWorkflowRunIdAndStage(workflowId,stage).orElseThrow(() ->
                new ResourceNotFoundException("Studio workflow task is unavailable."));
    }
}
