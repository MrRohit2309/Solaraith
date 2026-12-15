# Phase 2B — Approved Specification Integration

Baseline `main` at `4af5c420ebca2c4e973ccc356f4dfce9d1021cc4`.

**Closed on 15 December 2026.** Normal-environment activation succeeded and TaskFlow Pro v1.0 became the active release. The [isolated automated results](#final-results-and-evidence) cover 358 passing checks with zero failures or skips. The user separately confirmed [15 live frontend checks](#live-frontend-checks) on TaskFlow Pro.

## Implementation approach recorded before changes

1. Add an explicit Native interactive choice to New Project. Keep omitted policy on the existing Advanced path. Use the existing build generator discriminator to recover Native after a restart. Migration 003 already persists stage outputs, SHA-256 digests, dependency references and decision receipts. No new table or workflow mode is necessary.
2. Run deterministic stage handlers through the existing dispatcher with the Phase 2A Native worker policy. Reuse ownership locks, execution fences, current revision checks, the eight-stage graph and transactional publication. Keep human decisions separate from remote authorization.
3. Limit the first integration to browser record editors, including tasks with editable fields, status transitions and an optional dashboard. Use the existing template controls and SAGE v1 constraints. Make gaps and ambiguous requests visible before approval. Keep general natural-language interpretation and relationship enforcement out of scope.
4. Store the approved Requirement revision reference with the Architecture specification. Check scoped artifact dependencies and content digests before compiling. Provide a direct validated specification input to the trusted Node build without a prompt, proposal or arbitrary source. Rebuild and compare at Testing. Deliver only reviewed source, preview and ZIP after the final approval.
5. Extend the existing isolated harness with a deterministic browser run, policy and integrity regressions. Keep old interactive, Rules, Hybrid, restore and deletion checks. Retain sanitized evidence separately from previous milestones.

## Selection and compatibility

With stage reviews enabled, select **Native interactive · approved specification** on New Project. The existing reviews endpoint accepts an optional `policy` of `NATIVE` for an empty Studio project. Omission or `ADVANCED` preserves existing interactive behavior. Unknown values fail validation. Use the same workspace to resume, retry or reopen. Automatic builds cannot edit a Native workspace. Restore remains a separate versioned operation.

Migration 003 already stores review jobs and 004 retains accounting on deletion. The build generator `Interactive · Native` identifies the durable workspace. A numbered release uses `Native · Approved specification` and stores the approved template specification. No migration, new permission, external credential, Ollama model or additional agent is needed. Run the matching backend, Studio scripts and frontend together with the existing tooling root, local dependencies, Chrome and `SOLARAITH_STAGE_REVIEWS=true`. Drain older review workers before enabling this option. Earlier binaries do not know the Native discriminator and must not claim these jobs.

The dispatcher enters the existing Native generation policy. Only the deterministic handler receives this work. It has no inference service, skips remote consent scheduling and rejects remote authorization. Hybrid and Advanced keep their existing authorization paths. Rules, old unversioned templates and agent-source releases keep their established compilers and restore paths.

## From request to approved release

1. **Requirement** uses the local planner to draft a version-one document with project key, name, purpose, functions with stable IDs, one collection, ordered fields, optional status choices, CRUD operations, pages, capabilities, storage, theme, navigation, gap lists and provenance. The task profile proposes Title, Description, Priority and Status. The UI shows the proposal before approval. Detected gaps block approval on the server. A new feedback revision can add a field, dashboard or design preference. Use “Replace requirements: Manage tasks.” to resolve an unclear request by explicitly replacing it.
2. **Architecture** receives the approved document and binds the resulting SAGE v1 specification to the Requirement UUID and digest. It records capability IDs, a SHA-256 specification digest and deferrals alongside the specification. The existing foundation supplies generator version, entity and field IDs, constraints, operations, hash routes, search, filter and sort references, relationship descriptors and deterministic provenance. An additive edit preserves approved fields and their order. A changed upstream reference discards the prior architecture as an editing base.
3. **Frontend** sends only the approved specification, project key and browser-check flag to the compiler. The direct branch rejects extra input including prompts, patches and source. It validates the strict template schema, SAGE projection, scope, provenance, routes and supported modules before generating React and TypeScript. The worker compares the returned specification and its digest with the approval. The source manifest and preview remain candidates.
4. **Backend** and **Database** each require acknowledgement of deferral. Storage uses browser localStorage. Native preview snapshots are isolated by candidate revision. Released previews separate different collection layouts within the project. Schema changes do not migrate browser data.
5. **Testing** recompiles the approved input, including TypeScript, production bundling, template tests and Chrome checks. It compares the rebuilt source and preview with the reviewed candidate. **Code Review** checks the generated model against the approved identity, modules, collections, routing and navigation. **DevOps** prepares the file hashes and verified ZIP and preview digests. Final approval publishes the reviewed assets transactionally after checking all eight approvals and delivery hashes. Deployment stays deferred.

## Integrity and recovery

The PostgreSQL dispatcher lock serializes interactive claims. The existing project and build locks serialize decisions and protect publication. Each Native output binds project, build, workflow, stage, revision UUID and number, dependency references and typed handoff IDs and hashes. The scope checks on typed artifacts also verify owner, task and producing stage. The worker reconstructs current dependencies and checks approval receipt fingerprints, candidate digests and typed handoffs before execution and again under the completion lock. Approval performs the same graph checks. A missing or superseded dependency cannot be replaced with the newest artifact of the same type.

An identical decision request replays its receipt. Conflicting decisions cannot both advance a stage. Reopening requires the current impact digest and supersedes downstream heads while retaining history. Cancellation fences the running revision. Retry creates another revision. Progress callbacks check liveness and the completion transaction rejects a late result. Waiting reviews survive a restart. Interrupted work uses the existing failed-stage retry mechanism. SHA-256 provides consistency checking within the trusted database. These hashes are not signatures against an administrator who can rewrite all records.

## Changed files

- Backend service package — `StageReviewService.java`, `ReviewDispatcher.java`, `NativeReviewStages.java`, `StudioService.java`.
- Studio compiler — `backend/studio/native-review.mjs`, `plan.mjs`, `spec.mjs`, `build.mjs`. The SAGE foundation and trusted templates remain unchanged.
- Client — `src/services/studio.ts` and dashboard components `NewProject.tsx`, `Studio.tsx`, `StageReview.tsx`, `WebsitePreview.tsx`.
- Regression coverage — `StudioCompilerTest.java`, `backend/benchmarks/native-review.test.mjs` and `backend/benchmarks/stage-review.mjs`.
- Documentation and results — `PHASE2B.md`, `PROGRESS.txt` and sanitized JSON in `backend/benchmarks/evidence/phase2b/`.

## Boundaries and proposed Phase 2C

Native interactive supports a task list or one explicit collection such as “Track samples with name, quantity and status.” It supports at most eight required fields, text search, optional Status filtering, first-field A–Z sorting, a record count dashboard and existing navigation and theme choices. Priority is text. Choosing Done tracks task completion. Dashboard totals count all records. The review UI exposes the exact fields and limitations. Unfamiliar task vocabulary and additional collection clauses can require clarification. This bounded parser cannot infer arbitrary intent. Review the draft before approving it.

Edits accept a single field addition, dashboard addition, theme choice or navigation change. Later stages can be retried on failure. To change the approved design, reopen Requirement or Architecture. A newer release from a restore prevents the old workspace from publishing over that new head. Downloaded apps use project-scoped browser storage. There is no cross-version data migration, runtime relationship enforcement, authentication, production data service, deployment, global provider quota enforcement or real model quality assessment.

A proposed Phase 2C would add structured editing and a field-by-field change summary, with explicit compatibility decisions for stored records. Define tests for each supported schema change before expanding the template subset. This proposal is planning only.

## Reproducing verification on disposable fixtures

Use the installed Java 21, offline Maven cache, PostgreSQL, Node, project dependencies and local Chrome. Start from a packaged backend. The existing `bash backend/benchmarks/stage-review-db.sh --fixture` provisions the disposable `phase1_test` cluster on port 55532 and runs through migration 003. Apply the existing migration 004 only to that cluster using its private socket, role `review` and explicit database and port. Keep its generated passwords and JWT material inside the temporary directory.

- From `backend/`, use `mvn -o package '-Dtest=*Test,StudioMigrationIT' -Dsolaraith.test.review-cluster=true` with the absolute repository root as `solaraith.test.website-tooling` and the fixture password supplied privately through `PHASE2A_TEST_PASSWORD`.
- From the repository root run `node --test backend/benchmarks/studio-spec.test.mjs backend/benchmarks/native-review.test.mjs`. Check both TypeScript configurations with `--noEmit --incremental false`. Use `VITE_API_BASE_URL=http://127.0.0.1:19531/api` for the production build and direct Vite output to the fixture's `web` directory.
- Run `node backend/benchmarks/stage-review.mjs "$fixture" --native`, then the same harness without a flag and with `--deletion`, sequentially. They share loopback ports 19531–19533. Only the Native run disables mock inference and rejects every request to both configured inference endpoints. The compatibility runs use the local mock. Stop the fixture with `pg_ctl -D "$fixture/pg" -m fast -w stop`.

## Isolated verification on 15 December 2026

The offline backend package passed all 253 Maven tests across 31 suites, including 12 PostgreSQL integration tests. The other 241 cover services, policies, compilers and other backend behavior. All 202 compiled classes matched the packaged JAR. The Node suites passed 20 checks, comprising 11 existing Studio tests and 9 Native tests. Both frontend TypeScript projects and the Vite production build passed with 2,304 transformed modules. The repository lint command returned success with 15 warnings outside the changed files.

### SAGE Interactive TaskFlow

All 27 Native acceptance checks passed on the disposable cluster using Chrome, review HTTP endpoints and fixture-only SQL assertions. The backend had no external credentials and mock inference was off. Remote configuration was enabled solely to exercise policy isolation, with both inference URLs directed to a rejecting loopback listener. It received zero requests. The live and archive table fingerprints in the isolated fixture were unchanged across this run.

- Chrome selected Native interactive and displayed the structured requirements. Request Changes added Due Date in Requirement revision two. Restart preserved the pending approval. The first Architecture referenced that revision and digest. Architecture feedback added Owner without changing earlier field IDs. Neither downstream job appeared before its approval.
- The harness exercised duplicate approval replay and concurrent decisions, cancelled a running Frontend, resumed and retried. The cancelled revision produced no candidate or typed handoff. The successful revision identified the exact approved Architecture and the generated model matched the specification.
- Chrome created two tasks, edited Owner, changed status to Done, searched, filtered, sorted and reloaded. It confirmed persistence, deletion and the dashboard count. The fixture used keyboard activation for the embedded form and navigation controls. The compiler also ran its own headless Chrome checks.
- Both deferrals, Testing, Code Review and DevOps paused for approval. The first release contained the approved specification. Preview and source matched, and every downloaded ZIP entry matched the reviewed file. Reopening Requirement invalidated seven dependent heads without rewriting earlier approvals or the published ZIP.
- A second approval cycle generated a green version from the replacement approval. A direct Rules edit was refused. Restoring version one through the Studio API matched its historical specification, source, preview and ZIP. The compiler tests separately restored synthetic pre-SAGE source and an unversioned specification.
- Another owner and a different workflow could not use the review output. An unsupported Stripe payment requirement was reported and blocked. A modified Architecture with a recomputed database digest failed approval against the typed specification handoff.

Earlier development runs exposed an unrecognized priority-filter request, unparsed extra features and intermittent browser session and embedded control interactions. The final regression tests include the parser cases. The harness reopens isolated browser sessions around server restarts and compilation, and waits for the actual dashboard output. The final results below count each check once.

### Final results and evidence

| Check group | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Maven excluding PostgreSQL integration | 241 | 0 | 0 |
| PostgreSQL integration | 12 | 0 | 0 |
| Node specification and compiler | 20 | 0 | 0 |
| Native interactive | 27 | 0 | 0 |
| Phase 1 compatibility | 37 | 0 | 0 |
| Project deletion | 21 | 0 | 0 |
| **Total** | **358** | **0** | **0** |

Phase 1 exercised the existing Advanced interactive path with loopback mock inference, real compilation, browser review, recovery, historical reads and separate remote consent. Deletion covered Rules, automatic and interactive projects, worker conflicts, rollback and accounting retention on disposable records. Existing backend policy tests covered Native remote denial, local failure without fallback and Hybrid authorization for the exact workflow. These checks did not evaluate real provider quality.

[Verification summary](backend/benchmarks/evidence/phase2b/verification.json) contains suite counts, Node cases, production asset digests, the tested JAR digest and SHA-256 hashes of all 16 changed source and test files. [Browser and API checks](backend/benchmarks/evidence/phase2b/browser.json) contains the passing checks, first-release revision numbers and digests, specification and ZIP hashes, and accounting comparisons. No raw logs, private fixture configuration, database archives, screenshots or generated ZIPs are included.

The isolated test processes stopped and ports 55532 and 19531–19533 had no listeners. This test run did not access the normal database, activate the normal environment, download models, reset accounting, commit or push. SAGE Native Verification and TaskFlow Interactive were outside the fixture.

## Normal-environment activation and closure on 15 December 2026

The user reported that the offline Maven package returned `BUILD SUCCESS` in 1.439 seconds. Tests were intentionally skipped for activation packaging. The earlier 358 automated checks include the backend test run. Frontend TypeScript checks and the Vite production build passed, with 2,304 modules transformed in 444 ms. The backend and frontend started successfully. No new database migration was required.

### TaskFlow Pro

| Live Native interactive run | Confirmed value |
| --- | --- |
| Project ID | `ad7cbc5a-2161-47dc-a81c-665e5f3e84de` |
| Workflow ID | `5e349139-6af0-4dde-9711-09fc5539d64d` |
| Final approved specification SHA-256 | `fcb36bf37ebfc53995a8452d2da0a8beddac12526e34200684f69dc285ecaf31` |

The initial verbose requirements triggered ambiguity warnings. Requirement R2 resolved the ambiguity and included Due Date. Architecture R2 added Owner. The generated application preserved all six approved fields in order — Title, Description, Priority, Status, Due Date and Owner.

### Live frontend checks

The user manually confirmed all 15 checks in the normal environment. These checks are separate from the automated SAGE Interactive TaskFlow fixture.

| # | User-confirmed behavior | Result |
| ---: | --- | --- |
| 1 | Frontend generation completed without errors. | Pass |
| 2 | The application preview loaded. | Pass |
| 3 | The preview displayed all six approved fields. | Pass |
| 4 | Due Date used a date input. | Pass |
| 5 | Owner accepted text input. | Pass |
| 6 | Task creation worked. | Pass |
| 7 | Both Due Date and Owner could be edited. | Pass |
| 8 | Task status could be changed to Done. | Pass |
| 9 | Search found tasks by title or owner. | Pass |
| 10 | Status filtering worked. | Pass |
| 11 | Title sorting worked. | Pass |
| 12 | The dashboard record count updated. | Pass |
| 13 | Data persisted after reload. | Pass |
| 14 | Task deletion worked. | Pass |
| 15 | The Backend Agent waited for Frontend approval. | Pass |

### Live workflow and release

| Stage | User-confirmed decision |
| --- | --- |
| Requirement | R2 approved |
| Architecture | R2 approved |
| Frontend | R1 approved |
| Backend | Deferral acknowledged |
| Database | Deferral acknowledged |
| Testing | R1 approved |
| Code Review | R1 approved |
| DevOps | R1 final delivery approved |

The workflow completed successfully with **TaskFlow Pro v1.0 active**. Native generation produced deterministic source from the approved specification with **0 AI attempts and 0 reported tokens**. The user could access the source code and mobile preview. Actual deployment was explicitly deferred.

The user reported that `unzip -t TaskFlow-Pro-v1.0.zip` passed integrity checks for all 14 files and detected no compressed data errors. The live download was not independently executed or cryptographically compared with the approved archive during closure. The earlier ZIP comparisons apply only to the isolated fixtures.

### Reported PostgreSQL accounting

| Ledger | Records | Requests | Reserved tokens |
| --- | ---: | ---: | ---: |
| Live | 0 | 0 | 0 |
| Archived | 1 | 3 | 49,152 |

The user-reported totals matched the [Phase 2A baseline](PHASE2A.md). There were **0 additional recorded remote requests**. The documentation review did not query the normal database.

### Remaining limitations

Natural-language interpretation remains bounded. Native interactive supports one editable browser collection with up to eight required fields. Priority accepts free text without enforcing a fixed choice list. There is no runtime relationship enforcement or automatic browser-data migration. The generator produces no server or external database, and the application was not deployed. Real Ollama generation quality remains unverified and general-purpose application compilation remains incomplete. Phase 2C, SUI and SDE have not started.
