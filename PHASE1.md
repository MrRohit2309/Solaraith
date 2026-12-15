# Phase 1 implementation and acceptance report

**Phase 1 passed isolated acceptance on 15 December 2026.** The implementation continues the existing Studio agents and delivery pipeline on main at b5d937f. Interactive review is opt-in through migration 003 and the server flag. No implementation blocker remains for this phase. Normal activation and Phase 2 each require separate approval.

## Acceptance results

| Area | Status | Verification |
| --- | --- | --- |
| Each stage pauses, approved inputs and one-step advance | PASS | Eight approval decisions, validated input IDs and hashes, idle Architecture before approval, dispatcher lock released during review |
| Repeat changes, validation and history | PASS | Requirement r2 added due dates. Frontend r2 changed the theme. Invalid r3 exposed no source. Valid r4 was approved. Earlier versions remained inspectable. |
| Browser-only scope and delivery | PASS | Chrome acknowledged Backend and Database separately. Testing rebuilt the source. DevOps waited for approval. The release contained all seven approved files. |
| Dashboard and account persistence | PASS | New Project, Command Center link, Project Overview, stage output, feedback, source, preview, history, approval, refresh, actual sign-out and sign-in |
| Release and ZIP integrity | PASS | Browser download and API bytes matched the DevOps SHA-256. Every entry matched approved source. The preview matched the candidate. |
| Wait, queue and running recovery | PASS | Waiting state survived restart without inference. Queue recovered the same job after process death. Interrupted execution required one explicit retry. |
| Ownership, duplicates and races | PASS | Cross-owner reads, decisions, preview and source denied. Identical retries returned success. Obsolete revision, digest, request reuse and stale impact returned conflict. One competing decision succeeded. |
| Direct bypass protection | PASS | Legacy run, task, recovery, cancellation and artifact routes rejected the interactive run. The retained direct bulk-worker regression passed. |
| Cancellation, reopening and release retention | PASS | Cancellation blocked advance. Resume restored the candidate. Confirmed upstream change superseded seven downstream approvals. Release bytes and preview survived failed work and retry. |
| PostgreSQL and compatibility | PASS | Historical fingerprints matched on both rehearsals. Three modes and two seeded build sources were readable. Hibernate validated the migrated schema. The earlier Rules and automatic agent tests passed. |
| Durable records and accounting | PASS | PostgreSQL audit verified the published workspace's decisions and typed links. Separate inference consent was required. Seeded ledger content matched before and after. |
| Normal activation and live inference | NOT VERIFIED | Outside this authorization. All demonstration responses came from a loopback mock. |
| Project deletion | FAIL, separate reported issue | The reported foreign key conflict is documented below. Code and schema review confirmed the dependency. No normal data was deleted. |

**Prior results checked on 15 December.** The 30 retained Maven reports contain 230 unit tests and nine PostgreSQL integration tests, all passing, zero failures, errors and skips. The December 11 production build and 31-check browser/API transcript were retained as earlier results. The larger historical migration rehearsal covered 15 workflows, 24 builds, 72 typed handoffs and one ledger scope. Its matching pre/post digest was recovered from the transcript. The old temporary files had expired.

**New verification on 15 December.** Offline Maven compilation passed after the initial sandbox cache lock failure. Both TypeScript projects passed explicit no-emit checks. Vite built 2,304 modules for the isolated target. Oxlint exited 0 with 15 pre-existing empty-file warnings. A fresh synthetic fixture was required for the missing queue and download checks. Its pre/post digests matched. The first extended run stopped when the source locator also matched a file manifest. After scoping the assertion to the source object, all 37 checks passed with no browser page errors. The Maven test suite was counted from its XML reports, without a second full run.

**Scope and readiness.** The approved application profile uses browser storage. Testing and packaging repeat their supported validations and report requested changes. Changes to source or persistence require reopening the corresponding upstream stages. A single advisory lock serializes interactive execution across workers. The system is ready for a separately approved Phase 2 generation foundation. Its first integration point should be the persisted, approved specification and existing validation pipeline. Native generation and local deployment remain future phases.

### Evidence

The directory [backend/benchmarks/evidence/phase1](backend/benchmarks/evidence/phase1) contains the following files.

- [acceptance.json](backend/benchmarks/evidence/phase1/acceptance.json) records all 37 checks, mock calls, eight approved revision headers, release and ledger digests. [database.json](backend/benchmarks/evidence/phase1/database.json) records the audit and migration fingerprints. [surefire-summary.json](backend/benchmarks/evidence/phase1/surefire-summary.json) contains counts from the earlier 30 XML reports.
- [01-requirement.png](backend/benchmarks/evidence/phase1/01-requirement.png), [02-frontend.png](backend/benchmarks/evidence/phase1/02-frontend.png) and [03-revised.png](backend/benchmarks/evidence/phase1/03-revised.png) show the initial approval wait and the original and revised TaskFlow previews.
- [04-final-review.png](backend/benchmarks/evidence/phase1/04-final-review.png), [05-impact.png](backend/benchmarks/evidence/phase1/05-impact.png) and [06-release.png](backend/benchmarks/evidence/phase1/06-release.png) show the delivery decision, dependency confirmation and active version.
- [07-source.png](backend/benchmarks/evidence/phase1/07-source.png), [08-history.png](backend/benchmarks/evidence/phase1/08-history.png) and [TaskFlow.zip](backend/benchmarks/evidence/phase1/TaskFlow.zip) preserve the candidate source view, review history and actual browser download.

## Review model and API

An interactive submission is an unnumbered Studio build linked to the existing eight-task workflow. The queue stores the next stage as a database revision. The dispatcher claims one revision, releases the claim transaction, runs the existing stage implementation and commits its validated candidate together with its typed artifacts. During execution a PostgreSQL advisory lock serializes review workers. During human review there is no held worker, advisory lock, transaction or inference request. The scheduling interval defaults to 800 ms.

Each revision moves from QUEUED to RUNNING, then REVIEW or FAILED. Only an owner decision moves REVIEW to APPROVED. A feedback submission or retry creates a new UUID and stage-local revision number. The old content remains readable. The workspace reports AWAITING_REVIEW, STAGE_FAILED, CANCELLED or COMPLETED as appropriate. If remote mode is configured, AWAITING_REMOTE requires separate authorization. A queued job survives restart. An interrupted running stage becomes FAILED, with explicit retry so restarting cannot automatically repeat a charged call. Cancellation fences late writes. A call already sent can finish at its provider.

Migration 003 adds studio_reviews, studio_stage_revisions and studio_review_decisions. The candidate includes full structured stage output, specification, source and compiled preview where applicable. PostgreSQL checks its SHA-256 against the stored text. A partial unique index allows one current revision per stage. Legacy handoffs keep one artifact per build/type. Reviewed handoffs keep one artifact per revision/type and reference the matching build and producing agent. Approval checks the owner, revision UUID, number, content digest and current upstream approvals. Project/build locks serialize decisions. A receipt scoped to build and request UUID makes identical retries idempotent and rejects reuse with a different payload.

Reopening walks the existing typed dependency graph. The UI shows affected revisions and artifact hashes. Confirmation must match the fresh impact digest. Supersession and replacement enqueue commit together. Numbered releases have separate immutable source, preview and ZIP. Publication validates all eight current approvals and checks the ZIP bytes against DevOps' reviewed digest.

New Project exposes the interactive mode when the server advertises it. Project Overview and Command Center reopen the selected workspace. The review panel presents stage state, structured output, revision history, feedback, failed validation, retry/cancel/resume and confirmed reopening. Candidates use an owner-scoped, sandboxed preview. Backend and Database each present the browser-only scope for explicit acknowledgement. Testing and packaging rerun the existing checks. Changes to the application source belong in Frontend. Numbered delivery includes source and a preview. Hosting and native generation are outside Phase 1.

All paths below are relative to /api. Use the existing authenticated session. Let B be /projects/{project}/builds and R be B/{workspace}/review.

| Method and path | Result |
| --- | --- |
| GET /projects/review-availability | Feature flag as an enabled boolean |
| POST B/reviews | Accepts prompt and parent (latest numbered release UUID, or null). Returns id, workflowRunId, status and authorizationRequired. |
| GET B/reviews/summary?workflow={run} | Current stage heads for Command Center |
| GET R | Stage order, status, generator label, revision headers with feedback/dependencies and decision history |
| GET R/revisions/{revision} | Complete validated output of that revision |
| GET R/revisions/{revision}/source or /preview | Validated candidate files or compiled preview |
| GET R/revisions/{revision}/impact | Affected revisions, typed artifacts and confirmation digest |
| POST R/approve, /changes or /retry | Approve, request stage-specific changes, or retry a failed revision |
| POST R/reopen | Confirm the computed impact and supply revision feedback |
| POST R/cancel, /resume or /authorize | Cancel, resume or grant separate remote consent |
| GET B/{numbered-release}/zip | Existing ZIP download for the approved release |

A first submission can use this body.

```json
{"prompt":"Build TaskFlow with a task list and browser storage.","parent":null}
```

A change request uses the current revision header and a fresh request ID.

```json
{"requestId":"<fresh UUID>","revisionId":"<current UUID>","number":1,"digest":"<current SHA-256>","feedback":"Add a due date field"}
```

The success response echoes the request identifier as `{"requestId":"<same UUID>"}`. For reopening, add `"impact":"<digest from impact response>"`. A queued or failed revision without a candidate has a null digest. Stale and conflicting requests receive HTTP 409. A different owner receives HTTP 404. Reusing a request UUID requires the exact original decision body.

## File inventory

Paths below are relative to the repository root. The Java source base is `backend/src/main/java/com/solaraith/backend/`. The test base is `backend/src/test/java/com/solaraith/backend/service/`.

| Java source under the base | Purpose |
| --- | --- |
| controller/ProjectController.java | Advertise review availability |
| controller/StageReviewController.java | Route review reads and owner decisions |
| repository/ApplicationBuildRepository.java | Exclude interactive builds from legacy startup failure handling |
| service/StageReviewService.java | Persist transitions, revisions, decisions, impact, approvals and final publication |
| service/ReviewDispatcher.java | Claim durable jobs, release the worker and recover interruption |
| service/ReviewStageRunner.java | Run one stage from approved inputs, validate results and prepare typed handoffs |
| service/AgentArtifactStore.java | Save revision-scoped handoffs alongside legacy records |
| service/FrontendAgentService.java | Generate a fresh candidate for feedback |
| service/WorkflowStageExecutionService.java | Connect the agent and isolated candidate compiler |
| service/WebsiteBrief.java | Check the revision before inference |
| service/StudioService.java | Guard legacy cancellation and recovery |
| service/StudioWorkflowExecutionService.java | Reject direct bulk execution for an interactive build |

| Other paths | Purpose |
| --- | --- |
| backend/src/main/resources/application.yml | Default-off SOLARAITH_STAGE_REVIEWS switch |
| backend/migrations/003_stage_reviews.sql | Durable workspace, queue, decisions, revision history and handoff integrity |
| StudioMigrationIT.java under test base | Test migration, repeated artifacts and integrity in the separate cluster |
| StudioWorkflowExecutionServiceTest.java under test base | Block direct legacy worker dispatch |
| backend/benchmarks/stage-review-db.sh | Initialize a private fixture and compare historical fingerprints |
| backend/benchmarks/stage-review.mjs | Exercise controlled inference, PostgreSQL, HTTP, Chrome and crash recovery |
| src/components/dashboard/NewProject.tsx | Select interactive, automatic or Rules mode |
| src/components/dashboard/AgentCommandCenter.tsx | Navigate to the active review |
| src/components/dashboard/ProjectOverview.tsx | Resolve the linked project and workspace |
| src/components/dashboard/Studio.tsx | Integrate review history and numbered versions |
| src/components/dashboard/StageReview.tsx | Render eight stages, output, history and decision controls |
| src/components/dashboard/WebsitePreview.tsx | Load the selected candidate and isolate candidate preview storage from releases |
| src/components/dashboard/studio.css | Style review controls, history and output |
| src/services/studio.ts | Type and send authenticated review requests |
| src/store/dashboardStore.ts | Map review states to the dashboard |
| PROGRESS.txt and PHASE1.md | Preserve checkpoints, acceptance evidence and operating instructions |
| backend/benchmarks/evidence/phase1/surefire-summary.json | Retain per-suite test totals without raw test environment properties |

## Repeat the isolated verification

Run from the repository root with the existing Node dependencies, PostgreSQL tools, Maven cache and Chrome. The --fixture option creates an empty isolated schema from the existing backend package, applies 001 and 002, seeds history and compares fingerprints around 003. To rehearse an archived test restore, replace --fixture with a pre-002 isolated Studio dump path. The helper prints its newly created private directory to stdout.

```bash
set -e
ROOT="$PWD"
(cd backend && mvn -o -DskipTests package)
FIXTURE="$(bash backend/benchmarks/stage-review-db.sh --fixture)"
trap 'pg_ctl -D "$FIXTURE/pg" -m fast -w stop' EXIT
(cd backend && PHASE2A_TEST_PASSWORD="$(cat "$FIXTURE/db-pass")" mvn -o package '-Dtest=*Test,StudioMigrationIT' -Dsolaraith.test.review-cluster=true "-Dsolaraith.test.website-tooling=$ROOT")
node_modules/.bin/tsc --noEmit --incremental false -p tsconfig.app.json
node_modules/.bin/tsc --noEmit --incremental false -p tsconfig.node.json
npm run build
npm run lint
VITE_API_BASE_URL=http://127.0.0.1:19531/api node_modules/.bin/vite build --outDir "$FIXTURE/web"
node backend/benchmarks/stage-review.mjs "$FIXTURE"
git diff --check
```

## Later normal activation, subject to separate approval

These commands target the normal installation and were not executed. Use the normal backend environment with its existing database credentials and JWT secret. In the normal backend and Vite foreground terminals, stop only those two processes with Ctrl+C during the approved restart window. Leave PostgreSQL running. From a shell with the existing database role, take a backup and check the schema before applying migration 003 once.

```bash
set -e
cd '/Users/rohitsukale/TY SYLLABUS/Solaraith-main'
: "${DB_USERNAME:?Load the normal database role}"
export PGHOST=127.0.0.1 PGPORT=5432 PGDATABASE=solaraith_db PGUSER="$DB_USERNAME"
umask 077
BACKUP="$HOME/solaraith_db-pre-003-$(date +%Y%m%d-%H%M%S).dump"
pg_dump --format=custom --file="$BACKUP"
pg_restore --list "$BACKUP" >/dev/null
psql -X -v ON_ERROR_STOP=1 -c "select 'public.workflow_agent_artifacts'::regclass, 'public.remote_generation_ledger'::regclass;"
psql -X -v ON_ERROR_STOP=1 -f backend/migrations/003_stage_reviews.sql
psql -X -v ON_ERROR_STOP=1 -c "select 'public.studio_reviews'::regclass, 'public.studio_stage_revisions'::regclass, 'public.studio_review_decisions'::regclass;"
```

Start the backend from the normal backend environment, using the approved local generation configuration. Remote generation stays disabled for this startup. Existing remote budgets and ledger rows carry forward.

```bash
set -e
cd '/Users/rohitsukale/TY SYLLABUS/Solaraith-main'
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/solaraith_db
export JPA_DDL_AUTO=validate SOLARAITH_STAGE_REVIEWS=true SOLARAITH_REMOTE_ENABLED=false
export SOLARAITH_WEBSITE_TOOLING_ROOT="$PWD" CORS_ALLOWED_ORIGINS=http://localhost:5173
export SOLARAITH_MOCK_INFERENCE=false
export SOLARAITH_STUDIO_ORCHESTRATION_ENABLED=true
(cd backend && mvn -o -DskipTests package)
java -jar backend/target/backend-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1 --server.port=8080
```

SOLARAITH_STUDIO_ORCHESTRATION_ENABLED enables the existing automatic AI Agent Development option alongside interactive review. In a second terminal start the dashboard, and in a third terminal check the endpoints.

```bash
cd '/Users/rohitsukale/TY SYLLABUS/Solaraith-main'
VITE_API_BASE_URL=http://localhost:8080/api npm run dev -- --host localhost --port 5173 --strictPort
```

```bash
curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8080/api/auth/me
curl -fsS http://localhost:5173/ >/dev/null
```

Expect 401 for the anonymous auth probe and success for Vite. Sign in, open New Project, select Interactive eight-agent development, and inspect a local test project's Requirement candidate. Refresh and open the same review from Command Center. A feedback request should produce revision 2, with Architecture still waiting. Use local inference configured for the normal installation when electing to run that smoke test.

## Verification log

The fresh-session browser run displayed the revised cream theme and verified preservation of its source after a deliberately failing later revision. Both explicit tsc --noEmit checks passed.

### 15 December 2026 · Phase 1 evidence recovery

The last December 11 operation completed 31 TaskFlow checks, including the final ZIP, seven downstream approvals invalidated, worker interruption and explicit retry. The surviving console transcript recorded release 23dfb95e-f4cc-4a36-ad76-e96b47c49263 with ZIP SHA-256 07687964261adaa6fb903d394cb37f9d7fa7053844c0e4180990f5c279f06ca1. Both earlier historical fingerprints were bdbb4e4b6533ad779e55d64b92c982c25b7ec35f215b28717465ccaaa98ff164. The temporary December 11 cluster, isolated archive and screenshots have expired. The 30 retained Surefire XML files under backend/target/surefire-reports independently total 239 tests, including nine StudioMigrationIT cases, with zero failures, errors or skips. Next operation is to initialize a new isolated fixture for missing queued interruption, browser history/source and archive integrity evidence using the retained package.

Separate project deletion follow-up. ProjectServiceImpl.deleteProject invokes deleteByIdAndUserId. Project.workflowRuns cascades removal before the project's application builds are cleared, conflicting with migration 001 studio_build_scope_fk. Migration 003 cascades workspace removal from builds, revisions and decisions from workspaces and typed handoffs from revisions. A queued dispatch is a revision. The last_release reference must be cleared or its workspace removed before deleting that release separately. Decisions reference both their revision and actor. A future transactional deletion fix should lock the owned project, fence active work, remove dependent workspaces and builds before runs, and test linked and historical projects. Deletion is independent of review acceptance and remains a separate issue.

The fallback --fixture option in backend/benchmarks/stage-review-db.sh initialized an empty disposable cluster at /private/tmp/solaraith-review.kfqsE8Hq on 55532. The rehearsal used three historical workflow modes, two seeded source snapshots and one ledger scope. Both fingerprints were f44741dbb9d941bf3a7985e4242cac981d4a106ac4d50d952a5c70ed0dc484e1. The retained packaged classes matched the compiler outputs and application.yml. Both tsc checks and the isolated production Vite build passed. Lint exited 0 with 15 empty-file warnings outside the change set. The first extended run recorded its partial results in verification1.log.

The delayed-claim test held the isolated dispatcher lock, sent two identical approvals, stopped the test JVM before Architecture could start, and found one receipt plus a QUEUED revision in PostgreSQL. Restart ran that UUID once against the approved Requirement digest. Replaying the receipt produced no extra dispatch. Concurrent approval and feedback had one winner. Maven offline compile verified all classes current after allowing the cache lock. The second extended run continued through the ZIP checks.

## Earlier checkpoints, 11 December

Implementation in progress. Work is limited to opt-in interactive Studio builds. The existing website agents and compiler remain the execution path. Each queued stage revision is its own durable dispatch. Numbered releases remain separate from the review workspace. Integration verification will use disposable PostgreSQL, a loopback mock provider, and a separate backend. The normal database requires separate migration approval.


Migration 003 passed on a private PostgreSQL restore with 12 historical workflows, 24 builds, 72 typed handoffs and a seeded budget reservation. Historical fingerprints matched across migration. Hibernate started in validate mode. The initial 229 Maven tests passed including website-tooling checks. The application TypeScript build passed. The first live browser pass reached restart and owner checks and identified a legacy recovery route returning an internal-server response for a disabled path. Corrected that response and expanded the sign-out assertion. Acceptance harness is backend/benchmarks/stage-review.mjs.

Continuation verified DevOps waiting for a human decision in the private database. The prior browser process has exited. Final acceptance output was not recorded. Next: integrate cross-tab review updates and the command-center link, then repeat the isolated acceptance run and retain its transcript.
Cross-view integration complete. The Command Center links to the chosen review, and the workspace now refreshes after decisions from a second client. Added the direct legacy-worker refusal regression, per-inference revision fence, and affected-artifact digest list. Re-run Maven, TypeScript/Vite, lint and the isolated acceptance script before declaring completion.

The second 003 rehearsal preserved 15 historical workflows, 24 builds, 72 handoffs and one isolated ledger row. Command Center navigation, sign-out/sign-in, wait-state backend restart, optimistic concurrency and two Frontend revisions passed. Chrome disconnected at the revised preview in two acceptance runs. Next step is to exercise the persisted revision in a fresh browser and complete the remaining delivery/recovery checks. Added a PostgreSQL revision/handoff regression and a direct dispatcher guard test.

The offline Maven package including StudioMigrationIT passed 239 tests (230 unit and 9 PostgreSQL integration, zero failures, errors or skips). TypeScript project compilation and Vite production build passed. Lint exited successfully and reported 15 existing empty-file warnings. Chrome is repeating the demonstration with fresh authenticated sessions at the revised candidate and final delivery.

## Final checkpoint, 15 December

Acceptance passed 37/37 after narrowing the browser test selector to the actual source object. The test inspected original and revised previews, source, revision history, ordinary approval, both deferral acknowledgements, final release, downloaded ZIP, confirmed reopen, in-flight interruption, retry, cancellation, historical modes and separate consent. The SHA-256 matched the December 11 ZIP and all archived files matched the approved source. The read-only published-workspace audit found 16 decisions including eight approvals, 14 stage revisions, 13 typed artifacts, two intentionally failed revisions and zero scope, input or hash mismatches. The seeded ledger fingerprint matched. Retained eight PNGs, TaskFlow.zip, acceptance.json, database.json and surefire-summary.json under backend/benchmarks/evidence/phase1. The test JVM, local mock, Vite preview and disposable cluster have stopped. PostgreSQL files remain in the private fixture directory until temporary storage is cleared. The next authorized step requires separate approval for normal activation or Phase 2.

Final quality checks passed. After end-of-file whitespace cleanup, `mvn -o -f backend/pom.xml compile` compiled 112 sources. All 197 class files matched the previously tested JAR byte for byte. The shell and Node harness syntax checks, `git diff --check`, untracked-file whitespace checks and ZIP integrity check passed. A pattern scan of added text, new text files and ZIP contents found no likely credentials. No tracked files were deleted. The normal database and running development services were excluded from verification. All repository changes remain uncommitted.

## Normal Environment Activation — 15 December 2026

### Database Migration
- Normal database: solaraith_db.
- Backend and frontend stopped before migration.
- Secure PostgreSQL backup created (652 KB).
- Migration 003 applied successfully.
- All 13 database tables verified.
- Existing record counts preserved across eight checked tables.
- Three new review tables initialized successfully.
- Backend started with schema validation enabled.
- Frontend started successfully.

### Live Interactive Workflow Verification
Test project: TaskFlow Interactive.

Configuration:
- Interactive stage reviews enabled.
- Studio orchestration enabled.
- Remote AI generation disabled.
- Mock inference disabled.
- Local provider: Ollama llama3.2.

Verified:
- Interactive workflow selection and project creation.
- Requirement candidate generation.
- Manual approval gates.
- Requirement feedback and revision generation.
- Revision and feedback history.
- Approval-controlled Architecture Agent execution.
- Architecture feedback and revision generation.
- Frontend failure handling.
- Downstream execution blocked after frontend failure.

Local inference usage before frontend execution:
- Requirement R1: 336 tokens.
- Requirement R2: 535 tokens.
- Architecture R1: 460 tokens.
- Architecture R2: 786 tokens.
- Total: 2117 reported tokens.

### Known Limitations
- Requirement revision incorporated due dates but omitted
  overdue indicators and overdue dashboard statistics.
- Architecture revision did not incorporate the requested
  component separation and detailed task data model.
- Frontend R1 failed after two generation attempts.
- Validator reported: Expected TypeScript source,
  not an HTML document.
- Backend, Database, Testing, Code Review and DevOps
  remained waiting after frontend failure.
- Complete live end-to-end generation remains unverified.
- Project deletion foreign key issue remains unresolved.
- Full backup restoration has not been tested.
- Refresh persistence was not independently confirmed
  during this normal-environment session.

### Conclusion
Phase 1 interactive workflow mechanisms were verified
in the normal environment through frontend failure handling.
Full pipeline acceptance was previously completed using
mocked inference in an isolated environment.

Native generation quality and API-independent frontend
generation remain objectives for Phase 2 (SAGE).
