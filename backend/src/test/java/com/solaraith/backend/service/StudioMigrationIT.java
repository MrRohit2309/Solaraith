package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static com.solaraith.backend.service.AgentArtifact.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.entity.*;
import org.hibernate.cfg.Configuration;
import org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy;
import com.solaraith.backend.exception.ResourceNotFoundException;
import java.nio.file.*;
import java.time.Instant;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.junit.jupiter.api.*;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.mock.env.MockEnvironment;

/** Explicitly run with -Dtest=StudioMigrationIT. Never reads application datasource settings. */
class StudioMigrationIT {
    private static final boolean REVIEW_FIXTURE = Boolean.getBoolean("solaraith.test.review-cluster");
    private static final String PORT = REVIEW_FIXTURE ? "55532" : "55482";
    private static final String ROLE = REVIEW_FIXTURE ? "review" : "phase2a";
    private static final String URL = "jdbc:postgresql://127.0.0.1:"+PORT+"/";
    private static final String PASSWORD = System.getenv("PHASE2A_TEST_PASSWORD");
    private static final String PREVIOUS = """
            CREATE TABLE projects(id uuid PRIMARY KEY, user_id uuid NOT NULL);
            CREATE TABLE workflow_runs(id uuid PRIMARY KEY, project_id uuid REFERENCES projects,
                mode varchar(30) CHECK (mode IN ('FULL_STACK','FRONTEND_FIRST')), status varchar(30));
            CREATE TABLE workflow_tasks(id uuid PRIMARY KEY, workflow_run_id uuid REFERENCES workflow_runs,
                stage varchar(40), status varchar(30) CHECK(status IN ('WAITING','RUNNING','COMPLETED','FAILED')));
            CREATE TABLE agent_logs(id uuid PRIMARY KEY, workflow_task_id uuid REFERENCES workflow_tasks,
                artifact_path varchar(500), failure_category varchar(50), model_name varchar(100),
                prompt_tokens integer, completion_tokens integer, timestamp timestamp NOT NULL,
                message text NOT NULL, generation_source varchar(20));
            CREATE TABLE generated_files(id uuid PRIMARY KEY, workflow_run_id uuid REFERENCES workflow_runs,
                path varchar(500), generation_source varchar(20) NOT NULL DEFAULT 'AI');
            """;
    private final UUID owner=UUID.randomUUID(), project=UUID.randomUUID(), build=UUID.randomUUID(), run=UUID.randomUUID();
    private final AgentArtifactStore.Scope scope = new AgentArtifactStore.Scope(owner,project,build,run);
    private JdbcTemplate admin;
    private JdbcTemplate db;
    private AgentArtifactStore store;
    private String migration;
    private String ledgerMigration;
    private String testDatabase;

    private void disposableDatabase() throws Exception {
        assertNotNull(PASSWORD, "Provide only the isolated phase2a cluster password");
        admin = new JdbcTemplate(new DriverManagerDataSource(URL+(REVIEW_FIXTURE?"phase1_test":"phase2a_test"),ROLE,PASSWORD));
        assertEquals(PORT,admin.queryForObject("show port",String.class));
        String name = "phase2a_it_" + UUID.randomUUID().toString().replace("-","");
        admin.execute("CREATE DATABASE "+name+" TEMPLATE template0");
        testDatabase=name;
        db = new JdbcTemplate(new DriverManagerDataSource(URL+name,ROLE,PASSWORD));
        migration = Files.readString(Path.of("migrations/001_studio_foundation.sql"));
        ledgerMigration = Files.readString(Path.of("migrations/002_remote_generation_ledger.sql"));
        store = new AgentArtifactStore(db,new ObjectMapper());
    }

    @AfterEach void dropTestDatabase() {
        if(admin!=null && testDatabase!=null) admin.execute("DROP DATABASE IF EXISTS "+testDatabase);
    }

    private void previousSchema() throws Exception {
        disposableDatabase();
        db.execute(PREVIOUS);
        db.update("insert into projects values (?,?)",project,owner);
    }

    @Test void hibernatePersistsBothLinkedAndStandaloneAttempts() throws Exception {
        disposableDatabase();
        var cfg = new Configuration().setPhysicalNamingStrategy(new CamelCaseToUnderscoresNamingStrategy());
        for (var type : List.of(User.class,Project.class,WorkflowRun.class,WorkflowTask.class,Agent.class,
                AgentLog.class,GeneratedFile.class,ApplicationBuild.class)) cfg.addAnnotatedClass(type);
        cfg.getProperties().put("hibernate.connection.datasource",Objects.requireNonNull(db.getDataSource()));
        cfg.setProperty("hibernate.hbm2ddl.auto","update");
        try (var factory = cfg.buildSessionFactory()) {
            db.execute(migration);
            var linked = new ApplicationBuild();
            var historical = new ApplicationBuild();
            WorkflowRun w;
            try (var session = factory.openSession()) {
                var tx = session.beginTransaction();
                var p = new Project("Studio fixture","Local application",null);
                p.setStudio(true);
                session.persist(p);
                w = new WorkflowRun(p,WorkflowMode.STUDIO);
                session.persist(w);
                linked.project = p;
                linked.linkWorkflow(w);
                historical.project = p;
                historical.number = 1;
                historical.status = "COMPLETED";
                historical.finished = Instant.now();
                session.persist(historical);
                session.persist(linked);
                tx.commit();
            }
            try (var session = factory.openSession()) {
                assertNull(session.find(ApplicationBuild.class,historical.id).getWorkflowRun());
                assertEquals(w.getId(),session.find(ApplicationBuild.class,linked.id).getWorkflowRun().getId());
            }
        }
    }

    @Test void legacyAndNullModeHistorySurviveTwoMigrations() throws Exception {
        previousSchema();
        for (String mode : new String[]{null,"FULL_STACK","FRONTEND_FIRST"}) {
            var id = UUID.randomUUID();
            db.update("insert into workflow_runs values (?,?,?,'COMPLETED')",id,project,mode);
            db.update("insert into workflow_tasks values (?,?,'BACKEND','COMPLETED')",UUID.randomUUID(),id);
        }
        assertThrows(DataIntegrityViolationException.class,()->db.update(
                "insert into workflow_runs values (?,?,'STUDIO','PENDING')",run,project));
        db.execute(migration);
        db.execute(migration);
        assertEquals(3,count("workflow_runs where status='COMPLETED'"));
        assertEquals(1,count("workflow_runs where mode is null"));
        assertEquals(3,count("workflow_tasks where status='COMPLETED' and outcome_reason is null"));
        assertEquals(0,count("application_builds"));
        assertEquals(0,count("workflow_agent_artifacts"));
        assertEquals(1,count("projects where studio is null"));
    }

    @Test void historicalBuildsRemainUnlinkedAndUnchanged() throws Exception {
        previousSchema();
        db.execute("""
                ALTER TABLE projects ADD COLUMN studio boolean;
                CREATE TABLE application_builds(id uuid PRIMARY KEY,project_id uuid NOT NULL REFERENCES projects,
                    revision bigint, parent_id uuid, restored_from uuid, release_number integer, created timestamptz,
                    finished timestamptz, status varchar(255), generator varchar(255), allowance integer, attempts integer,
                    tokens integer, prompt text, stages text, summary text, specification text, changed text,
                    files text, preview text, archive bytea, UNIQUE(project_id,release_number));
                """);
        for (int n=1;n<=2;n++) db.update("""
                insert into application_builds(id,project_id,release_number,status,files,archive)
                values (?,?,?,'COMPLETED','historical',decode('010203','hex'))
                """,UUID.randomUUID(),project,n);
        db.execute(migration);
        db.execute(migration);
        assertEquals(2,count("application_builds where workflow_run_id is null and status='COMPLETED' "+
                "and files='historical' and encode(archive,'hex')='010203'"));
        assertEquals(0,count("workflow_runs"));
        assertEquals(0,count("workflow_tasks"));
    }

    private void setupRun() {
        db.execute(migration);
        db.update("update projects set studio=true where id=?",project);
        db.update("insert into workflow_runs values (?,?,'STUDIO','RUNNING')",run,project);
        insertBuild(build,project,run);
        for (var stage:TaskStage.values()) db.update("""
                insert into workflow_tasks(id,workflow_run_id,stage,status) values (?,?,?,'RUNNING')
                """, UUID.randomUUID(),run,stage.name());
    }
    private void insertBuild(UUID id, UUID p, UUID w) {
        db.update("""
                insert into application_builds(id,project_id,workflow_run_id,allowance,attempts,tokens,status)
                values (?,?,?,0,0,0,'RUNNING')
                """,id,p,w);
    }
    private int count(String table) { return db.queryForObject("select count(*) from "+table,Integer.class); }
    private UUID task(Type type) {
        return db.queryForObject("select id from workflow_tasks where workflow_run_id=? and stage=?",
                UUID.class,run,type.producer.name());
    }

    @Test void validAndInvalidModesStatusesLinksAndKeys() throws Exception {
        previousSchema();
        setupRun();
        assertThrows(DataIntegrityViolationException.class,()->insertBuild(UUID.randomUUID(),project,run));
        assertThrows(DataIntegrityViolationException.class,()->insertBuild(UUID.randomUUID(),project,UUID.randomUUID()));
        var other = UUID.randomUUID();
        db.update("insert into projects values (?,?,true)",other,owner);
        assertThrows(DataIntegrityViolationException.class,()->db.update(
                "update application_builds set project_id=? where id=?",other,build));
        assertThrows(DataIntegrityViolationException.class,()->db.update("update workflow_runs set mode='UNKNOWN'"));
        assertThrows(DataIntegrityViolationException.class,()->db.update("update workflow_tasks set status='UNKNOWN'"));
        assertThrows(DataIntegrityViolationException.class,()->db.update(
                "update workflow_tasks set status='DEFERRED',outcome_reason='BROWSER_ONLY' where stage='FRONTEND'"));
        assertEquals(2,db.update("update workflow_tasks set status='DEFERRED',outcome_reason='BROWSER_ONLY' where stage in ('BACKEND','DATABASE')"));
        assertEquals(6,db.update("update workflow_tasks set status='CANCELLED',outcome_reason='CANCELLED_BY_USER' where status='RUNNING'"));
        db.execute(migration);
        assertEquals(2,count("workflow_tasks where status='DEFERRED'"));
        assertEquals(6,count("workflow_tasks where status='CANCELLED'"));
    }

    private Entry entry(Type type, List<Ref> inputs) {
        var deferred = List.of(TaskStage.BACKEND,TaskStage.DATABASE);
        var required = Arrays.stream(TaskStage.values()).filter(v->!deferred.contains(v)).toList();
        String hash = AgentArtifactStore.sha256("fixture");
        Output output = switch(type) {
            case REQUIREMENTS -> new Requirements(List.of("R1"),List.of());
            case SPEC -> new Specification(List.of("cart"),List.of("catalog"),hash);
            case PLAN -> new Plan(required,deferred);
            case SOURCE -> new Source(Map.of("src/App.tsx",hash));
            case BACKEND -> new Backend(true,List.of());
            case DATABASE -> new Database(true,"localStorage/v1");
            case TESTS -> new Tests(true,true,true,BrowserCheck.DISABLED);
            case REVIEW -> new Review(List.of("R1"),List.of(),"0".repeat(64));
            case DELIVERY -> new Delivery(hash,hash,true);
        };
        boolean skip = deferred.contains(type.producer);
        boolean ai = type == Type.SPEC;
        var time = Instant.parse("2026-01-01T00:00:00Z");
        return new Entry(type,inputs,output,ai?Method.AI_ASSISTED:Method.DETERMINISTIC,
                skip?Validation.DEFERRED:Validation.PASSED,time,time,skip?Diagnostic.BROWSER_ONLY:null,
                ai?new Usage("ollama","fixture",1,4,2):null);
    }

    @Test void nineTypedArtifactsRoundTripIncludingPersistedDeferredStages() throws Exception {
        previousSchema();
        setupRun();
        db.update("""
                update workflow_tasks set status='DEFERRED',outcome_reason='BROWSER_ONLY'
                where workflow_run_id=? and stage in ('BACKEND','DATABASE')
                """,run);
        var refs = new EnumMap<Type,Ref>(Type.class);
        for (var type:Type.values()) {
            Entry input = entry(type,type.requires.stream().map(refs::get).toList());
            var ref = store.append(scope,task(type),input);
            refs.put(type,ref);
            assertEquals(input,store.read(scope,ref));
        }
        assertEquals(9,count("workflow_agent_artifacts"));
        assertThrows(DataIntegrityViolationException.class,()->db.update(
                "update workflow_agent_artifacts set output_content='{}' where artifact_type='requirements.json'"));
        assertThrows(DataIntegrityViolationException.class,()->db.update(
                "update workflow_agent_artifacts set task_id=? where artifact_type='requirements.json'",task(Type.TESTS)));
        db.update("update workflow_agent_artifacts set schema_version=2 where artifact_type='requirements.json'");
        assertThrows(IllegalArgumentException.class,()->store.read(scope,refs.get(Type.DELIVERY)));
        db.update("update workflow_agent_artifacts set schema_version=1 where artifact_type='requirements.json'");
        db.update("update workflow_agent_artifacts set inputs=jsonb_set(inputs,'{0,sha256}',to_jsonb(repeat('0',64))) where artifact_type='application-spec.json'");
        assertThrows(IllegalArgumentException.class,()->store.read(scope,refs.get(Type.DELIVERY)));
    }

    @Test void interactiveDispatchAndLateUsageAreIdempotentAndRevisionScoped() throws Exception {
        previousSchema();
        setupRun();
        db.execute("create table users(id uuid primary key)");
        db.execute(ledgerMigration);
        db.execute(Files.readString(Path.of("migrations/003_stage_reviews.sql")));
        // Match the original Hibernate agent log columns omitted by the minimal legacy fixture.
        db.execute("""
                alter table agent_logs add column level text, add column attempt_number integer,
                  add column termination_reason text, add column generation_duration_ms bigint
                """);
        db.update("update application_builds set revision=0 where id=?",build);
        db.update("insert into studio_reviews(build_id) values (?)",build);
        UUID id=UUID.randomUUID();
        db.update("""
                insert into studio_stage_revisions(id,build_id,stage,number,state,feedback,inputs)
                values (?,?,'FRONTEND',1,'RUNNING','','[]')
                """,id,build);
        var header=new StageReviewService.Header(id,TaskStage.FRONTEND,1,true,"RUNNING",null,"",null,null,Instant.now());
        var task=new WorkflowTask();
        task.setId(task(Type.SOURCE));
        var work=new StageReviewService.Work(scope,header,task,"",null,Map.of(),false,GenerationPolicy.ADVANCED);
        var journal=new ReviewUsage(db,new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource())));
        var session=journal.session(work);
        var options=new AiService.Inference("fixture",8192,2600,0.1,Duration.ofSeconds(60));
        var first=session.next(FrontendWebsite.APP,options);
        first.dispatch();
        assertThrows(com.solaraith.backend.exception.DuplicateResourceException.class,
                ()->journal.session(work).next(FrontendWebsite.APP,options).dispatch());
        var result=new AiService.ArtifactResult(null,"fixture",null,17,"stop",150,options);
        first.returned(result);
        first.returned(result);
        session.rejected(FrontendWebsite.APP,"HTML","Remove document tags.");
        var last=session.next(FrontendWebsite.APP,options);
        last.dispatch();
        db.update("update application_builds set status='CANCELLED' where id=?",build);
        last.returned(result);
        last.returned(result);
        assertThrows(com.solaraith.backend.exception.DuplicateResourceException.class,
                ()->session.next(FrontendWebsite.STYLE,options).dispatch());
        assertEquals("2:34:CANCELLED",db.queryForObject(
                "select attempts||':'||tokens||':'||status from application_builds where id=?",String.class,build));
        assertEquals(2,count("agent_logs where prompt_tokens is null and completion_tokens=17"));
        assertEquals(1,count("agent_logs where failure_category='HTML' and attempt_number=1"));
        assertEquals(0,count("remote_generation_ledger"));
    }

    @Test void reviewMigrationPreservesLegacyHandoffAndScopesRepeatedArtifactsToRevisions() throws Exception {
        previousSchema();
        setupRun();
        var requirements=entry(Type.REQUIREMENTS,List.of());
        var old=store.append(scope,task(Type.REQUIREMENTS),requirements);
        db.execute("create table users(id uuid primary key)");
        db.execute(ledgerMigration);
        db.execute(Files.readString(Path.of("migrations/003_stage_reviews.sql")));
        assertEquals(requirements,store.read(scope,old));
        assertThrows(DataIntegrityViolationException.class,()->store.append(scope,task(Type.REQUIREMENTS),requirements));
        db.update("insert into studio_reviews(build_id) values (?)",build);
        for(int n=1;n<=2;n++) {
            var id=UUID.randomUUID();
            db.update("insert into studio_stage_revisions(id,build_id,stage,number,current,state,feedback,inputs) "+
                    "values (?,?,'REQUIREMENT',?,true,'RUNNING','','[]')",id,build,n);
            var ref=store.append(scope,task(Type.REQUIREMENTS),requirements,id);
            assertEquals(requirements,store.read(scope,ref));
            assertThrows(DataIntegrityViolationException.class,()->store.append(scope,task(Type.REQUIREMENTS),requirements,id));
            assertThrows(DataIntegrityViolationException.class,()->db.update(
                    "update studio_stage_revisions set state='REVIEW',output='{}',digest='wrong' where id=?",id));
            db.update("update studio_stage_revisions set current=false where id=?",id);
        }
        assertEquals(3,count("workflow_agent_artifacts"));
    }

    @Test void failedInputsCannotFeedAnotherStage() throws Exception {
        previousSchema();
        setupRun();
        var base = entry(Type.REQUIREMENTS,List.of());
        var failed = new Entry(base.type(),base.inputs(),base.output(),base.method(),Validation.FAILED,
                base.started(),base.finished(),Diagnostic.CHECK_FAILED,null);
        var ref = store.append(scope,task(Type.REQUIREMENTS),failed);
        assertEquals(failed,store.read(scope,ref));
        assertThrows(IllegalArgumentException.class,()->store.append(scope,task(Type.SPEC),entry(Type.SPEC,List.of(ref))));
    }

    @Test void isolationAndHashMismatchFailClosed() throws Exception {
        previousSchema();
        setupRun();
        var first = entry(Type.REQUIREMENTS,List.of());
        var id = task(Type.REQUIREMENTS);
        var ref = store.append(scope,id,first);
        assertThrows(DataIntegrityViolationException.class,()->store.append(scope,id,first));
        var fake = new Ref(ref.id(),ref.type(),"0".repeat(64));
        assertThrows(IllegalArgumentException.class,()->store.read(scope,fake));
        assertThrows(IllegalArgumentException.class,()->store.append(scope,task(Type.SPEC),entry(Type.SPEC,List.of(fake))));
        assertThrows(ResourceNotFoundException.class,()->store.append(scope,task(Type.TESTS),first));
        var foreign = UUID.randomUUID();
        for (var denied : List.of(new AgentArtifactStore.Scope(foreign,project,build,run),
                new AgentArtifactStore.Scope(owner,foreign,build,run), new AgentArtifactStore.Scope(owner,project,foreign,run),
                new AgentArtifactStore.Scope(owner,project,build,foreign))) {
            assertThrows(ResourceNotFoundException.class,()->store.read(denied,ref));
            assertThrows(ResourceNotFoundException.class,()->store.append(denied,id,first));
        }
        var secondRun = UUID.randomUUID();
        var secondBuild = UUID.randomUUID();
        var secondTask = UUID.randomUUID();
        db.update("insert into workflow_runs values (?,?,'STUDIO','RUNNING')",secondRun,project);
        insertBuild(secondBuild,project,secondRun);
        db.update("insert into workflow_tasks(id,workflow_run_id,stage,status) values (?,?,'ARCHITECTURE','RUNNING')",
                secondTask,secondRun);
        var second = new AgentArtifactStore.Scope(owner,project,secondBuild,secondRun);
        assertThrows(ResourceNotFoundException.class,()->store.append(second,secondTask,entry(Type.SPEC,List.of(ref))));
        db.update("update workflow_runs set status='CANCELLED'");
        assertThrows(ResourceNotFoundException.class,()->store.append(scope,task(Type.SPEC),entry(Type.SPEC,List.of(ref))));
        assertEquals(1,count("workflow_agent_artifacts"));
    }

    private TransactionTemplate transactions() {
        return new TransactionTemplate(new DataSourceTransactionManager(Objects.requireNonNull(db.getDataSource())));
    }

    @Test void lateWorkerRechecksProjectAfterDeletionCommits() throws Exception {
        previousSchema();
        var limits = new RemoteGenerationLimits(new MockEnvironment(), db);
        var executed = new AtomicBoolean();
        var worker = transactions().execute(status -> {
            assertTrue(ProjectExecutionFence.tryDelete(db, project));
            db.update("delete from projects where id=?", project);
            var future = CompletableFuture.runAsync(() ->
                    limits.withinWorkflow(project, run, () -> executed.set(true)));
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (count("pg_locks where locktype='advisory' and not granted and database=" +
                    "(select oid from pg_database where datname=current_database())") == 0) {
                if (System.nanoTime() > deadline) fail("Worker never reached the deletion fence");
            }
            return future;
        });
        Objects.requireNonNull(worker).get(5, TimeUnit.SECONDS);
        assertFalse(executed.get());
    }

    @Test void providerFinishingAfterCancellationStillProtectsItsProject() throws Exception {
        previousSchema();
        var limits = new RemoteGenerationLimits(new MockEnvironment()
                .withProperty("app.generation.remote.enabled","true"), db);
        var started = new CompletableFuture<Void>();
        var finish = new CompletableFuture<Void>();
        var stopped = new CompletableFuture<Void>();
        limits.approveWorkflow(project, run);
        try {
            limits.withinWorkflow(project, run, () -> {
                Thread.startVirtualThread(() -> {
                    try (var ignored = limits.retainProviderFence()) {
                        started.complete(null);
                        finish.orTimeout(10,TimeUnit.SECONDS).join();
                    } finally {
                        stopped.complete(null);
                    }
                });
                started.orTimeout(5,TimeUnit.SECONDS).join();
                limits.revokeWorkflow(project, run);
            });
            transactions().executeWithoutResult(status -> {
                assertFalse(ProjectExecutionFence.tryDelete(db, project));
                assertTrue(ProjectExecutionFence.tryDelete(db, UUID.randomUUID()));
            });
        } finally {
            finish.complete(null);
        }
        stopped.get(5,TimeUnit.SECONDS);
        transactions().executeWithoutResult(status -> assertTrue(ProjectExecutionFence.tryDelete(db, project)));
    }

    @Test void retiredWorkflowCannotObtainFreshLedgerEvenIfIdentifiersAreReused() throws Exception {
        previousSchema();
        setupRun();
        db.execute(ledgerMigration);
        db.execute(Files.readString(Path.of("migrations/004_project_deletion.sql")));
        db.update("""
                insert into remote_generation_archive(project_id,workflow_id,request_count,reserved_tokens,
                    estimated_cost,app_requests,style_requests,unavailable_failures,blocked,updated_at,reconstructed)
                values(?,?,3,9000,0.125,1,1,2,true,now(),false)
                """,project,run);
        assertThrows(DataIntegrityViolationException.class, () -> db.update("""
                insert into remote_generation_ledger(project_id,workflow_id,request_count,reserved_tokens,
                    estimated_cost,app_requests,style_requests,unavailable_failures)
                values(?,?,1,100,0,0,0,0)
                """,project,run));
        assertEquals(1,count("remote_generation_archive where request_count=3 and blocked"));
        assertEquals(0,count("remote_generation_ledger"));
    }

    @Test void remoteRequestReservationSurvivesLimitsServiceRestart() throws Exception {
        previousSchema();
        setupRun();
        db.execute(ledgerMigration);
        var env = new MockEnvironment()
                .withProperty("app.generation.remote.enabled","true")
                .withProperty("app.generation.remote.gemini-free-tier","true")
                .withProperty("SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED","true")
                .withProperty("app.generation.remote.gemini-daily-limit","500")
                .withProperty("app.generation.remote.gemini-daily-remaining","490")
                .withProperty("app.generation.remote.max-requests","1")
                .withProperty("app.generation.remote.max-tokens","16384")
                .withProperty("app.generation.remote.max-estimated-cost-usd","0")
                .withProperty("app.generation.remote.input-usd-per-million-tokens","0")
                .withProperty("app.generation.remote.output-usd-per-million-tokens","0");
        var inference = new AiService.Inference("gemini-3.5-flash-lite",8192,8192,null,
                Duration.ofSeconds(30),"openai-compatible");
        var request = new GenerationProvider.Request(GenerationCapability.WEBSITE,
                FrontendWebsite.APP,"synthetic",null,inference);
        var first = new RemoteGenerationLimits(env,()->0L,nanos->{},db);
        first.approveWorkflow(project,run);
        reserve(first,request);

        assertEquals(1,count("remote_generation_ledger"));
        assertEquals(1,db.queryForObject("select request_count from remote_generation_ledger where workflow_id=?",
                Integer.class,run));
        assertEquals(16384L,db.queryForObject("select reserved_tokens from remote_generation_ledger where workflow_id=?",
                Long.class,run));

        var restarted = new RemoteGenerationLimits(env,()->0L,nanos->{},db);
        restarted.approveRecovery(project,run);
        var failure = assertThrows(AiService.GenerationFailure.class,()->reserve(restarted,request));
        assertEquals("BUDGET",failure.category());
        assertEquals(1,db.queryForObject("select request_count from remote_generation_ledger where workflow_id=?",
                Integer.class,run));
    }

    private void reserve(RemoteGenerationLimits limits,GenerationProvider.Request request) {
        limits.withinWorkflow(project,run,()->{
            try {
                limits.reserve(request);
            } catch(InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError(interrupted);
            }
        });
    }
}
