# Transactional project deletion

**Maintenance milestone completed on 15 December 2026.** The deletion fix and migration 004 were activated in the normal environment. The next planned milestone is Phase 2 — SAGE (Solaraith Adaptive Generation Engine).

The implementation builds on `main` at `bc73a20` and retains migrations 001 through 003 and the existing `DELETE /api/projects/{id}` endpoint.

## Normal environment · 15 December 2026

The user reported the following activation results for `solaraith_db` and confirmed both live deletion checks. The automated tests and screenshots below come from a separate disposable environment.

| Check | Live result |
| --- | --- |
| Builds | Backend Maven package, frontend TypeScript checks and Vite production build passed. |
| PostgreSQL backup | Created `~/Solaraith-backups/solaraith_db-pre-004-20261215-133049.dump`. Archive listing verification passed. A full restore was not tested. |
| Migration | Migration 004 applied successfully. PostgreSQL created `remote_generation_archive`. The `protect_retired_generation_scope` trigger was enabled (`O`). |
| Startup | Backend and frontend started successfully. Remote AI generation remained disabled throughout activation. |
| Empty disposable project | Deletion passed, confirmed by the user. |
| Project with a linked workflow | Deletion passed, confirmed by the user. |
| Cleanup | 0 disposable projects remaining, 0 orphaned application builds and 0 orphaned workflow runs. |
| Projects | 7 existing projects remained, including 1 **TaskFlow Interactive**. The original **TaskFlow** project was no longer present in the live database. |
| Remote accounting | 0 live ledger records and 1 archived record. The archived record belongs to the original **TaskFlow** project. |

The TaskFlow archive retained **3 requests**, **49,152 reserved tokens**, **$0 estimated cost**, **1 application request** and **0 styling requests**. The flag `reconstructed = false` means the counters came directly from the ledger. They represent historical usage.

The live checks covered the counts and records listed above. No exhaustive comparison of production data was performed.

## Incident and fix

Spring Data's derived project delete loaded the parent and let Hibernate cascade removal to workflow runs. A linked Studio build still referenced its run through `studio_build_scope_fk`. PostgreSQL correctly rejected that order.

`ProjectServiceImpl` now delegates to a separate Spring-managed `ProjectDeletionService`. A single transaction uses `ProjectRepository.lockOwned` and the same datasource for all JDBC statements. Missing and foreign-owned projects return 404. Active or contested execution returns 409 with cancellation and retry instructions. Success returns 204. The dashboard keeps the project and confirmation dialog on error and announces the server message through an alert. It refreshes the list after success.

The service locks execution state, archives accounting and deletes in dependency order.

1. Remove the project's review workspaces. Their decisions and stage revisions cascade, including durable dispatch records and revision-scoped handoffs. This removes the outgoing `last_release` reference before deleting a numbered release.
2. Remove application builds. The migration 001 foreign key removes remaining typed handoffs.
3. Remove all generated files by project, including historical files without a run. Remove logs via scoped task and workflow joins.
4. Remove tasks, runs and finally the owned project. The existing live ledger cascade occurs after archival. Any failed statement rolls back the archive insert and all deletes. Other projects and shared agent definitions stay outside this scope.

## Concurrency and recovery

- Studio submission, review decisions and legacy workflow creation lock the project row. Legacy start, retry and task transitions serialize on the workflow row. Review dispatch claims a build using `FOR UPDATE SKIP LOCKED`. Its existing advisory pair `(1936876916, 1)` only serializes review dispatchers.
- The independent protection for deletion uses one PostgreSQL bigint advisory key per project, derived by folding the two halves of its UUID. The separate bigint namespace avoids the review dispatcher's pair. A key collision could cause a temporary false conflict. Ownership and data selection use full UUIDs.
- Legacy `WorkflowExecutionService`, automatic and Rules `StudioService`, and `ReviewDispatcher` all enter `RemoteGenerationLimits.withinWorkflow`. The shared session lock covers their worker lifetime, including local work with remote generation disabled. A queued callback acquires the lock and rechecks project existence before execution. After a successful delete it exits. A rollback leaves the project available to the worker.
- An inherited remote provider thread retains the worker's lock through reservation and response accounting. A cancelled worker can therefore keep deletion blocked while it drains. The last holder unlocks the session. PostgreSQL releases session locks when a connection dies. The worker holds one additional database connection during execution. Human approval waits hold none.
- Deletion acquires the owned project row, tries the exclusive transaction advisory lock, then locks runs and builds in UUID order with NOWAIT. It reads committed statuses after those locks. An active worker or a competing row transition results in conflict instead of a circular wait. Locks last until commit or rollback.
- Queued and running builds, and running workflows outside a paused review, block deletion. A prepared build, a waiting review, a pending authorization and a failed review can be removed when no worker holds the lock. A terminal label alone cannot override a live worker. A stale running legacy workflow may require cancellation or existing recovery before deletion.

## Accounting and operational limits

Migration `backend/migrations/004_project_deletion.sql` adds `remote_generation_archive` with the original scope as its primary key. It retains the ledger's request count, reserved tokens, exact numeric estimated cost, application and styling request counts, failure/backoff state, block flag and update timestamp. It stores an archive timestamp and a reconstruction flag. Project source, prompts, credentials and user profiles are excluded. Existing live rows keep their foreign key to workflows.

For runs without a ledger row, deletion reuses the restart accounting logic while historical logs, generated files and remote artifact usage remain readable. Those records are marked reconstructed. They depend on available evidence and provider configuration. Exact historical costs cannot be recovered from missing records. The current estimator records zero cost for reconstructed history.

A trigger rejects a new live reservation for an archived project/workflow UUID pair. Existing runtime counters and configured limits are preserved. A different workflow has its own budget. The archive supplies an audit record and a retired-scope guard. The Gemini free-tier request counter is process-local. A global provider quota across new workflow IDs, processes or restarts requires separate enforcement. The supported deletion path is the authenticated service. Direct administrative SQL can bypass its archival step.

The advisory lock requires PostgreSQL session affinity for the worker connection. Use the configured direct PostgreSQL datasource or session pooling. Size the pool for simultaneous execution locks, worker transactions and requests. A disconnected session loses its lock. Database foreign keys, revision checks, worker status checks and the archive guard remain in effect. Avoid mixed-version workers during activation.

## Automated tests in isolation · 15 December 2026

The tests ran with migration 004 in a disposable PostgreSQL cluster with a private socket and port 55532. The HTTP tests used the packaged Spring application with Hibernate validation, loopback mocked inference and an isolated production frontend. The deletion tests create a fresh user and restrict DELETE requests to project IDs created by that run. The isolated services and cluster were stopped after verification.

| Check | Result |
| --- | --- |
| Maven offline package | PASS, 242 of 242 across 30 suites, including 230 unit tests and 12 PostgreSQL integration tests. Zero failed, errored or skipped. [Per-suite counts](backend/benchmarks/evidence/project-deletion/surefire.json) |
| Deletion API, PostgreSQL and Chrome | PASS, 19 of 19. [Check list](backend/benchmarks/evidence/project-deletion/deletion.json) |
| Existing Phase 1 workflow | PASS, 37 of 37 on the final package, covering eight approvals, restart recovery, preview, ZIP integrity and unchanged mock-run ledger. [Compatibility evidence](backend/benchmarks/evidence/project-deletion/phase1-compatibility.json) |
| Repository checks | PASS, git diff --check, new-file whitespace inspection and syntax checks on both Node scripts |
| Real dashboard | PASS, Chrome clicked Delete on an active project and saw [the conflict](backend/benchmarks/evidence/project-deletion/deletion-conflict.png). The test cancelled via API, waited for worker exit, retried the open modal and verified HTTP 204 and [the refreshed dashboard](backend/benchmarks/evidence/project-deletion/deletion-success.png). |
| Ownership and scope | PASS, foreign deletion returned 404. The owner's other project stayed readable. Other fixture builds and live ledger rows kept the same fingerprints. |
| Data dependencies | PASS, empty, historical file, legacy run, Rules, linked automatic, paused review, failed, cancelled, multiple revisions and numbered delivery cases |
| Concurrency | PASS, running legacy, automatic and interactive workers, queued Rules build, cancelling worker, competing row lock, unrelated concurrent deletion, post-commit delayed worker and late provider reference |
| Rollback | PASS, a disposable foreign key rejected the final project delete. The expected HTTP 500 left the project, two builds, one review, nine revisions, nine decisions, ten typed artifacts, eight tasks, workflow and original ledger intact. The archive insert rolled back. |
| Accounting | PASS, all seeded values including cost and timestamps survived. An older usage log yielded one blocked reservation for 1,500 tokens. The retired scope rejected a fresh ledger. |
| Frontend | PASS, both explicit TypeScript checks and npm production build. Lint exited 0 with 15 pre-existing empty-file warnings outside the changes. |

The initial compile exposed a missing constructor argument. The first 16 deletion checks passed after that correction. Extending the suite to a concurrent row claim exposed an HTTP 500 for PostgreSQL lock-unavailable code 55P03. The fix handles both Spring's translated lock exception and this specific untranslated SQLSTATE. The final run passed the expanded suite. Repeated runs are counted once.

## Isolated verification commands

From the repository root with the existing Maven cache, Node dependencies, Chrome and PostgreSQL tools. The test scripts use a new private database on 55532 and loopback services on 19531–19533. Run in a dedicated shell.

```bash
set -e
ROOT="$PWD"
(cd backend && mvn -o -DskipTests package)
FIXTURE="$(bash backend/benchmarks/stage-review-db.sh --fixture)"
trap 'pg_ctl -D "$FIXTURE/pg" -m fast -w stop' EXIT
psql -X -v ON_ERROR_STOP=1 -h "$FIXTURE" -p 55532 -U review -d phase1_test -f backend/migrations/004_project_deletion.sql
(cd backend && PHASE2A_TEST_PASSWORD="$(cat "$FIXTURE/db-pass")" mvn -o package '-Dtest=*Test,StudioMigrationIT' -Dsolaraith.test.review-cluster=true "-Dsolaraith.test.website-tooling=$ROOT")
node_modules/.bin/tsc --noEmit --incremental false -p tsconfig.app.json
node_modules/.bin/tsc --noEmit --incremental false -p tsconfig.node.json
npm run build
npm run lint
VITE_API_BASE_URL=http://127.0.0.1:19531/api node_modules/.bin/vite build --outDir "$FIXTURE/web"
node backend/benchmarks/stage-review.mjs "$FIXTURE"
node backend/benchmarks/stage-review.mjs "$FIXTURE" --deletion
git diff --check
```

## Activation reference for environments still on migration 003

**Migration 004 is already installed on `solaraith_db`. Do not reapply it there.** The following commands are a reference for a separate local environment still on 003. Start at the repository root, set `PGDATABASE` to the target database and use its existing credentials. Drain in-flight work and stop the old backend instances and frontend for that environment. Leave PostgreSQL running.

```bash
set -e
(cd backend && mvn -o -DskipTests package)
npm run build
: "${DB_USERNAME:?Load the existing database role}"
: "${PGDATABASE:?Select a database still on migration 003}"
export PGHOST=127.0.0.1 PGPORT=5432 PGDATABASE PGUSER="$DB_USERNAME"
umask 077
mkdir -p "$HOME/Solaraith-backups"
BACKUP="$HOME/Solaraith-backups/${PGDATABASE}-pre-004-$(date +%Y%m%d-%H%M%S).dump"
pg_dump --format=custom --file="$BACKUP"
pg_restore --list "$BACKUP" >/dev/null
psql -X -v ON_ERROR_STOP=1 -c "select current_database(), 'public.studio_reviews'::regclass, 'public.remote_generation_ledger'::regclass, to_regclass('public.remote_generation_archive');"
```

Confirm the expected database, both prerequisite tables and an empty final column. Apply 004 once. The migration role needs schema creation and ledger trigger privileges. The backend role needs access to read and insert archive records.

```bash
psql -X -v ON_ERROR_STOP=1 -f backend/migrations/004_project_deletion.sql
psql -X -v ON_ERROR_STOP=1 -c "select 'public.remote_generation_archive'::regclass, tgname, tgenabled from pg_trigger where tgrelid='public.remote_generation_ledger'::regclass and tgname='protect_retired_generation_scope';"
```

Verify that the query returns one row with `tgenabled = O` before starting the backend.

```bash
export SPRING_DATASOURCE_URL="jdbc:postgresql://127.0.0.1:5432/$PGDATABASE"
export JPA_DDL_AUTO=validate SOLARAITH_STAGE_REVIEWS=true SOLARAITH_REMOTE_ENABLED=false
export SOLARAITH_WEBSITE_TOOLING_ROOT="$PWD" CORS_ALLOWED_ORIGINS=http://localhost:5173
java -jar backend/target/backend-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1 --server.port=8080
```

In a second terminal at the repository root, start the frontend.

```bash
VITE_API_BASE_URL=http://localhost:8080/api npm run dev -- --host localhost --port 5173 --strictPort
```

Check `curl -s -o /dev/null -w '%{http_code}\n' http://localhost:8080/api/auth/me` for anonymous HTTP 401. Verify the dashboard loads and existing projects are readable. Use a newly created disposable project for any separately approved deletion smoke test.

If activation fails, stop the updated workers, preserve the backup and keep the additive archive and trigger in place. An older backend still has the deletion bug. Suspend deletion until the fixed backend is available. A committed deletion requires data recovery from a backup. Restoring an old ledger wholesale could lose subsequent reservations.

## Files and responsibilities

| File | Change |
| --- | --- |
| `backend/migrations/004_project_deletion.sql` | Add durable retirement records and prevent reuse of archived ledger scopes |
| `backend/src/main/java/com/solaraith/backend/repository/ProjectRepository.java` | Remove the derived delete method |
| `backend/src/main/java/com/solaraith/backend/service/ProjectServiceImpl.java` | Delegate authenticated deletion, inject dependencies through the constructor |
| `backend/src/main/java/com/solaraith/backend/service/ProjectDeletionService.java` | Lock, validate, archive and delete in one Spring transaction |
| `backend/src/main/java/com/solaraith/backend/service/ProjectExecutionFence.java` | Manage shared worker sessions and the exclusive deletion lock |
| `backend/src/main/java/com/solaraith/backend/service/WorkflowServiceImpl.java` | Serialize new workflow creation against project deletion |
| `backend/src/main/java/com/solaraith/backend/service/RemoteGenerationLimits.java` | Guard worker execution and preserve historical usage |
| `backend/src/main/java/com/solaraith/backend/service/OpenAiCompatibleGenerationProvider.java` | Keep the lock until provider accounting finishes after worker cancellation |
| `src/components/dashboard/Dashboard.tsx` | Announce deletion errors in the existing modal |
| `backend/src/test/java/com/solaraith/backend/service/StudioFoundationTest.java` | Exercise the ownership lock on workflow creation |
| `backend/src/test/java/com/solaraith/backend/service/StudioMigrationIT.java` | Add queued-worker, late-provider and retired-scope PostgreSQL regressions |
| `backend/benchmarks/stage-review.mjs` | Reuse the isolated server, Chrome and loopback mock with an optional deletion suite |
| `backend/benchmarks/project-deletion.mjs` | Exercise owner APIs, concurrent jobs, browser retry, accounting and rollback |
| `backend/benchmarks/evidence/project-deletion/` | Retain the three isolated JSON reports and two dashboard screenshots linked above |
| `PROGRESS.txt`, `PROJECT_DELETION_FIX.md` | Record isolated tests, normal activation results and verification limits |
