package com.solaraith.backend.repository;

import com.solaraith.backend.entity.ApplicationBuild;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.Instant;
import java.util.*;

public interface ApplicationBuildRepository extends JpaRepository<ApplicationBuild,UUID> {
    interface CancellationScope {
        UUID getProjectId();
        UUID getWorkflowRunId();
    }

    interface Info {
        UUID getId();
        UUID getWorkflowRunId();
        UUID getParentId();
        UUID getRestoredFrom();
        Integer getNumber();
        Instant getCreated();
        Instant getFinished();
        String getStatus();
        String getGenerator();
        String getPrompt();
        String getSummary();
        String getStages();
        String getChanged();
        String getSpecification();
        int getAllowance();
        int getAttempts();
        int getTokens();
    }
    @Query("""
            select b.id as id, run.id as workflowRunId, b.parentId as parentId,
                   b.restoredFrom as restoredFrom, b.number as number, b.created as created,
                   b.finished as finished, b.status as status, b.generator as generator,
                   b.prompt as prompt, b.summary as summary, b.stages as stages,
                   b.changed as changed, b.specification as specification,
                   b.allowance as allowance, b.attempts as attempts, b.tokens as tokens
            from ApplicationBuild b left join b.workflowRun run
            where b.project.id = :projectId order by b.created desc
            """)
    List<Info> findAllByProjectIdOrderByCreatedDesc(@Param("projectId") UUID projectId);
    Optional<ApplicationBuild> findByProjectIdAndId(UUID projectId, UUID id);
    @Query("select b.project.id as projectId, run.id as workflowRunId from ApplicationBuild b left join b.workflowRun run where b.id = :id")
    Optional<CancellationScope> findCancellationScopeById(UUID id);
    @org.springframework.data.jpa.repository.Lock(jakarta.persistence.LockModeType.PESSIMISTIC_WRITE)
    @Query("select b from ApplicationBuild b where b.project.id = :projectId and b.id = :id")
    Optional<ApplicationBuild> lockForCancellation(UUID projectId, UUID id);

    @Query("select b.id from ApplicationBuild b where b.finished is null and b.status <> 'PREPARED' and (b.generator is null or b.generator not like 'Interactive%')")
    List<UUID> unfinished();
}
