package com.solaraith.backend.service;

import com.solaraith.backend.exception.DuplicateResourceException;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.repository.ProjectRepository;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.jdbc.UncategorizedSQLException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
class ProjectDeletionService {
    private final ProjectRepository projects;
    private final JdbcTemplate db;
    private final RemoteGenerationLimits limits;

    ProjectDeletionService(ProjectRepository projects, JdbcTemplate db, RemoteGenerationLimits limits) {
        this.projects = projects;
        this.db = db;
        this.limits = limits;
    }

    @Transactional
    public void delete(UUID project, UUID owner) {
        projects.lockOwned(project, owner).orElseThrow(() ->
                new ResourceNotFoundException("Project not found with id: " + project));

        // Never wait on a worker that may itself need the project row to finish.
        if (!ProjectExecutionFence.tryDelete(db, project)) throw busy();
        try {
            lockExecutionState(project);
        } catch (CannotAcquireLockException conflict) {
            throw busy();
        } catch (UncategorizedSQLException failure) {
            // Spring's default JDBC translator can leave PostgreSQL NOWAIT untranslated.
            if ("55P03".equals(failure.getSQLException().getSQLState())) throw busy();
            throw failure;
        }
        archiveUsage(project);

        // Remove workspaces before numbered releases (last_release). The 003
        // cascades remove decisions, revisions and their typed artifacts together.
        db.update("""
                delete from studio_reviews s using application_builds b
                where s.build_id=b.id and b.project_id=?
                """, project);
        // Migration 001 also cascades legacy typed handoffs from builds.
        db.update("delete from application_builds where project_id=?", project);
        db.update("delete from generated_files where project_id=?", project);
        db.update("""
                delete from agent_logs l using workflow_tasks t, workflow_runs w
                where l.workflow_task_id=t.id and t.workflow_run_id=w.id and w.project_id=?
                """, project);
        db.update("""
                delete from workflow_tasks t using workflow_runs w
                where t.workflow_run_id=w.id and w.project_id=?
                """, project);
        db.update("delete from workflow_runs where project_id=?", project);
        if (db.update("delete from projects where id=? and user_id=?", project, owner) != 1) {
            throw new IllegalStateException("Project deletion did not complete.");
        }
    }

    private void lockExecutionState(UUID project) {
        // Legacy start/retry lock the run. Review claims lock the build with SKIP LOCKED.
        // Acquire both before inspecting statuses in a fresh READ COMMITTED statement.
        db.queryForList("select id from workflow_runs where project_id=? order by id for update nowait",
                UUID.class, project);
        db.queryForList("select id from application_builds where project_id=? order by id for update nowait",
                UUID.class, project);
        Boolean active = db.queryForObject("""
                select exists (
                    select from application_builds b where b.project_id=?
                    and (b.status in ('QUEUED','RUNNING') or (b.finished is null
                         and b.status not in ('PREPARED','AWAITING_REVIEW','AWAITING_REMOTE','STAGE_FAILED')))
                ) or exists (
                    select from workflow_runs w where w.project_id=? and w.status='RUNNING'
                    and not exists (
                        select from application_builds b join studio_reviews s on s.build_id=b.id
                        where b.workflow_run_id=w.id and b.status in ('AWAITING_REVIEW','AWAITING_REMOTE','STAGE_FAILED')
                    )
                )
                """, Boolean.class, project, project);
        if (Boolean.TRUE.equals(active)) throw busy();
    }

    private void archiveUsage(UUID project) {
        // Existing rows are authoritative, including the exact cost, backoff and block state.
        db.update("""
                insert into remote_generation_archive
                    (project_id,workflow_id,request_count,reserved_tokens,estimated_cost,app_requests,
                     style_requests,unavailable_failures,unavailable_since,blocked,updated_at,reconstructed)
                select project_id,workflow_id,request_count,reserved_tokens,estimated_cost,app_requests,
                       style_requests,unavailable_failures,unavailable_since,blocked,updated_at,false
                from remote_generation_ledger where project_id=? for update
                """, project);
        var missing = db.queryForList("""
                select w.id from workflow_runs w where w.project_id=? and not exists (
                    select from remote_generation_ledger l where l.project_id=w.project_id and l.workflow_id=w.id)
                """, UUID.class, project);
        for (UUID workflow : missing) limits.archiveLegacyUsage(project, workflow);
    }

    private static DuplicateResourceException busy() {
        return new DuplicateResourceException(
                "This project has queued or running work. Cancel it or wait for it to finish, then retry deletion.");
    }
}
