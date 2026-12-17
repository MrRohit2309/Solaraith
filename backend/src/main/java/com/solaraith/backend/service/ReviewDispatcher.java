package com.solaraith.backend.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** The connection-scoped lock is released by PostgreSQL on process death. */
@Component
@EnableScheduling
@ConditionalOnProperty(name="app.studio.review.enabled",havingValue="true")
class ReviewDispatcher {
    private static final Logger LOG=LoggerFactory.getLogger(ReviewDispatcher.class);
    private final StageReviewService reviews;
    private final ReviewStageRunner stages;
    private final NativeReviewStages nativeStages;
    private final RemoteGenerationLimits limits;
    private final JdbcTemplate db;
    private final ReviewUsage usage;
    private final AdaptiveStudio stagesAis;

    ReviewDispatcher(StageReviewService reviews,ReviewStageRunner stages,RemoteGenerationLimits limits,JdbcTemplate db, NativeReviewStages nativeStages, ReviewUsage usage, AdaptiveStudio stagesAis) {
        this.stagesAis=stagesAis;
        this.usage=usage;
        this.nativeStages=nativeStages;
        this.reviews=reviews;this.stages=stages;this.limits=limits;this.db=db;
    }
    @Scheduled(fixedDelayString="${app.studio.review.poll-ms:800}")
    public void dispatch() {
        db.execute((ConnectionCallback<Void>)connection->{
            try(var sql=connection.createStatement()) {
                try(var lock=sql.executeQuery("select pg_try_advisory_lock(1936876916,1)")) {
                    lock.next(); if(!lock.getBoolean(1))return null;
                }
                try {
                    var work=reviews.claim();
                    if(work!=null) execute(work);
                } finally {sql.execute("select pg_advisory_unlock(1936876916,1)");}
            }
            return null;
        });
    }
    private void execute(StageReviewService.Work work) {
        var scope=work.scope();
        limits.withinWorkflow(scope.project(),scope.workflow(),work.policy(),()->{
            try {
                ReviewStageRunner.Result result;
                if(work.policy()==GenerationPolicy.NATIVE) {
                    reviews.verifyNativeWork(work);
                    result=nativeStages.execute(work,()->reviews.requireRunning(work));
                } else {
                    if(work.remote()) limits.approveWorkflow(scope.project(),scope.workflow());
                    result=work.adaptive()?stagesAis.execute(work,()->reviews.requireRunning(work),usage.session(work)):stages.execute(work.task(),work.prompt(),work.revision().feedback(),work.previous(),work.approved(),()->reviews.requireRunning(work),usage.session(work));
                }
                reviews.finish(work,result);
            } catch(Exception ex) {
                LOG.warn("Interactive stage {} failed ({})",work.revision().stage(),ex.getClass().getSimpleName());
                String reason=ex instanceof IllegalArgumentException || ex instanceof IllegalStateException || ex instanceof AiService.GenerationFailure
                        ? WorkflowArtifactCheckpoint.sanitizeReason(ex.getMessage()):"Stage execution failed. Check server diagnostics and retry.";
                reviews.fail(work,reason);
            }
        });
    }
}
