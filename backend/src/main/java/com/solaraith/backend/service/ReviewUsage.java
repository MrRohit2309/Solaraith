package com.solaraith.backend.service;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** Durable provider events, independent of the later candidate publication transaction. */
@Component
final class ReviewUsage {
    private final JdbcTemplate db;
    private final TransactionTemplate tx;

    ReviewUsage(JdbcTemplate db, PlatformTransactionManager manager) {
        this.db = db;
        tx = new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    Session session(StageReviewService.Work work) { return new Session(work); }

    final class Session {
        private final StageReviewService.Work work;
        private final Map<String,Integer> numbers = new HashMap<>();
        private final Map<String,UUID> ids = new HashMap<>();

        Session(StageReviewService.Work work) { this.work = work; }

        // Allocate on the serial stage worker. Only the provider can commit a dispatch.
        Attempt next(String path, AiService.Inference options) {
            int number = numbers.merge(path, 1, Integer::sum);
            UUID id = UUID.nameUUIDFromBytes((work.revision().id()+":"+path+":"+number).getBytes(StandardCharsets.UTF_8));
            ids.put(path,id);
            return new Attempt(id,work,path,number,options);
        }

        void rejected(String path, String category, String diagnostic) {
            UUID id = ids.get(path);
            if (id == null) return;
            tx.executeWithoutResult(status -> db.update("""
                    update agent_logs set level='ERROR',failure_category=?,message=message || ?
                    where id=? and failure_category is null
                    """,category," · "+WorkflowArtifactCheckpoint.sanitizeReason(diagnostic),id));
        }
    }

    final class Attempt {
        private final UUID id;
        private final StageReviewService.Work work;
        private final String path;
        private final int number;
        private final AiService.Inference options;

        Attempt(UUID id, StageReviewService.Work work, String path, int number, AiService.Inference options) {
            this.id=id; this.work=work; this.path=path; this.number=number; this.options=options;
        }

        void dispatch() {
            tx.executeWithoutResult(status -> {
                var h = work.revision();
                var scope = work.scope();
                int locked = db.update("""
                        update application_builds b set attempts=attempts+1, revision=revision+1
                        where id=? and project_id=? and workflow_run_id=? and status='RUNNING'
                        and exists(select 1 from studio_stage_revisions r where r.build_id=b.id
                          and r.id=? and r.stage=? and r.current and r.state='RUNNING')
                        """,scope.build(),scope.project(),scope.workflow(),h.id(),h.stage().name());
                StageReviewService.require(locked==1,"Stage dispatch is no longer current.");
                int inserted = db.update("""
                        insert into agent_logs(id,workflow_task_id,level,timestamp,message,artifact_path,
                          attempt_number,model_name,generation_source)
                        values(?,?,'INFO',now(),?,?,?,?,'AI') on conflict(id) do nothing
                        """,id,work.task().getId(),h.stage()+" r"+h.number()+" "+h.id()+" · provider="+options.provider()
                                +" context="+options.context()+", maxOutput="+options.maxOutput()
                                +" · provider dispatch",path,number,label(options.model()));
                // A duplicate rolls back the counter increment as well.
                StageReviewService.require(inserted==1,"Duplicate inference dispatch.");
            });
        }

        private String label(String model) { return model.substring(0, Math.min(100,model.length())); }

        void returned(AiService.ArtifactResult result) {
            tx.executeWithoutResult(status -> {
                // Late responses may settle their own dispatch, never publish or reopen a revision.
                if (db.queryForList("select id from application_builds where id=? for update",UUID.class,
                        work.scope().build()).isEmpty()) return;
                int updated = db.update("""
                        update agent_logs set model_name=?,prompt_tokens=?,completion_tokens=?,
                          termination_reason=?,generation_duration_ms=? where id=? and generation_duration_ms is null
                        """,label(result.modelName()),result.promptTokens(),result.completionTokens(),
                        result.finishReason(),result.durationMs(),id);
                if (updated==1) db.update("""
                        update application_builds set tokens=tokens+?,revision=revision+1 where id=?
                        """,Math.addExact(Objects.requireNonNullElse(result.promptTokens(),0),
                                Objects.requireNonNullElse(result.completionTokens(),0)),work.scope().build());
            });
        }
    }
}
