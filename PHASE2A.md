# Phase 2A — SAGE native generation foundation

15 December 2026 · `main` · baseline `827bb1ed44319258cad3a5c7789e926e62881de0`

**Phase 2A implementation and normal-environment activation are complete.** The milestone had **334 combined checks with zero reported failures**. The earlier isolated suite passed 321 automated checks. The user subsequently confirmed 13 manual checks in the live environment. The activation builds and database observations are not counted again.

SAGE (Solaraith Adaptive Generation Engine) now gives the existing Studio template compiler an internal execution policy and a versioned description of the application it can produce. **Rule-Based Studio with AI-assisted planning off is the credential-free path.** It builds a browser application without calling a model. The existing eight agents, review decisions and delivery workflow remain in place.

## Normal-environment activation · 15 December 2026

The user reported the following activation results. The retained automated evidence covers the earlier isolated runs.

| Step | Result |
| --- | --- |
| Backend packaging | Offline Maven package returned `BUILD SUCCESS` in 1.542 seconds. Backend tests were intentionally skipped during activation packaging. |
| Frontend | TypeScript checks and the Vite production build passed. Vite transformed 2,304 modules in 454 ms. |
| Startup | Backend and frontend started successfully. No new database migration was required. |
| Inference settings | Remote inference and mock inference were disabled. External API credentials were unset in the backend launch terminal. |

### User-confirmed manual Native verification

The user verified **SAGE Native Verification** (`838de205-3e29-4d92-a0b0-8f48eb320caf`) in Rule-Based Studio with AI-assisted planning disabled. **All 13 manual checks passed.**

| # | Live check | Result |
| ---: | --- | --- |
| 1 | Application generation completed successfully | Pass |
| 2 | The application preview loaded | Pass |
| 3 | A task could be created | Pass |
| 4 | A task could be edited | Pass |
| 5 | A task could be deleted | Pass |
| 6 | Task completion tracking worked | Pass |
| 7 | Search and filtering worked | Pass |
| 8 | Dashboard statistics updated correctly | Pass |
| 9 | Data persisted after reloading the preview | Pass |
| 10 | The responsive layout worked | Pass |
| 11 | Source code was accessible | Pass |
| 12 | The project ZIP downloaded successfully | Pass |
| 13 | Remote generation accounting remained unchanged | Pass |

### Reported PostgreSQL results

The live totals matched the previously recorded accounting baseline. **No additional remote requests were recorded.** The three archived requests predate this verification.

| Accounting table | Records | Requests | Reserved tokens |
| --- | ---: | ---: | ---: |
| `remote_generation_ledger` | 0 | 0 | 0 |
| `remote_generation_archive` | 1 | 3 | 49,152 |

Both regression projects remained present in the live database.

| Project | Project ID |
| --- | --- |
| SAGE Native Verification | `838de205-3e29-4d92-a0b0-8f48eb320caf` |
| TaskFlow Interactive | `40e6df89-995a-42a7-9f18-35181d10fd2e` |

## Architecture and reuse

- `StudioService` validates the project owner, parent release and request. It prepares or queues a build and publishes the result under the existing build revision and cancellation checks. `application_builds.specification` already stores JSON as text. The added fields require no database migration, DTO change, provider, package or model download.
- `StudioCompiler` runs Node in a separate temporary directory with a limited environment. Both `plan.mjs` and `build.mjs` use `spec.mjs`. Its Zod schemas validate the additive patch, collection layout and supported modules. The existing templates, trusted source comparison, TypeScript, Vite, generated regression tests, preview and ZIP validation remain the compiler. No model writes executable code on this path.
- `ApplicationContractFormat` describes HTTP routes, Java service signatures and PostgreSQL tables for a different workflow. Requiring it for browser-only Studio would invent server dependencies. The new contract extends the browser specification instead.
- `AiService` selects a provider per capability using the existing defaults and overrides. Ollama handles local interpretation. The OpenAI-compatible adapter retains its authorization, provider restrictions, request reservation, accounting and execution fence. The structured planner retains its existing restriction on remote profiles.
- Linked template builds can invoke agents for reports even when source is deterministic. `StudioWorkflowExecutionService` records their provider and model separately from the planner. It keeps the existing specification hash and checks that planning and compilation agree. `AgentArtifact` and `AgentArtifactStore` retain their version-one typed dependencies, owner scope and validation rules.
- Interactive builds still use `StageReviewService`, `ReviewDispatcher` and `ReviewStageRunner`. Owner approval, feedback, revision identity, input digests, cancellation, restart recovery and release checks are unchanged. An engineering approval does not grant permission for remote inference. The existing project execution fence still surrounds workers, including unlinked Rules jobs.

## Policy selection and enforcement

The server derives policy from the accepted execution path. There is no new mode selector or request field. The policy is fixed on the queued attempt and bound to the existing workflow execution context. The existing authorization endpoint reconstitutes the policy for a prepared build from the stored generator.

| Policy | Existing entry point | Provider behavior |
| --- | --- | --- |
| NATIVE | Explicit `RULES` with `ai=false`, including when orchestration and remote settings are enabled | Local rules and deterministic templates. No AI request or remote consent is needed. |
| NATIVE with interpretation | Unlinked `ai=true` template planning with orchestration and remote generation disabled | Only the `studio/spec.json` planning request may use local Ollama. Invalid configuration or provider failure stops the build. There is no external fallback. |
| HYBRID | Orchestrated AI-assisted template planning with remote generation enabled | Remains `PREPARED` until the owner authorizes this project and workflow. Agents and the planner use their configured providers. Templates produce the source. Approval permits assistance but does not prove a remote call occurred. |
| ADVANCED | Automatic AI Agent Development, interactive review, legacy workflows and other linked Studio builds, including locally orchestrated AI planning | Existing provider routing, workflow-specific permissions and recovery behavior continue. |

Existing requests without a mode keep their orchestration rules. Explicit Rules requests with AI turned off avoid orchestration. Remote-enabled assisted builds still require orchestration. Restoring an existing release preserves its saved specification and generation history.

`AiService` checks the selected inference before calling a provider. `RemoteGenerationLimits` checks authorization again at the remote adapter and reservation boundary. Native rejects remote use even with an explicit grant or operator allowlist entry. Hybrid requires current explicit consent and rejects allowlist-only access, revocation and expired execution. Inherited threads cannot open a nested workflow to replace either restricted policy with the legacy default. Legacy allowlist behavior remains available for Advanced.

Local assistance in restricted scopes requires an HTTP loopback Ollama base URL and rejects cloud-labelled models. These checks rely on a trusted local daemon and its configuration. They cannot attest to what a locally administered proxy or model alias does. Leave AI-assisted planning off for a fully deterministic build.

## Specification contract

`backend/studio/sage.mjs` adds a strict optional `sage` object to the existing Studio JSON. New template builds from the backend provide the policy. The planner provider comes from the inference result, outside the AI patch. Existing standalone proposal callers without attribution keep the unversioned format.

| Data | Representation and constraints |
| --- | --- |
| Identity and capabilities | Existing `key`, `name`, `purpose`, `category`, `roles`, `modules`, `collections` and `criteria`. The key must match the project when editing or restoring. |
| Versions | `sage.specificationVersion = 1` and `sage.generatorVersion = studio-templates/1`. Unknown versions fail validation. |
| Entities and fields | Editable board, ledger and custom records expose project-scoped IDs. Custom collections keep their existing `records-N` storage slot. Each field uses its entity ID and immutable field position. Additive edits preserve IDs. Reordering or replacing saved fields requires a separate migration design. |
| Types and validation | Text, email, date, numeric and choice constraints mirror the current forms. They describe required values, maximum lengths, numeric bounds and steps, or allowed choices as applicable. |
| Operations and relationships | Records expose create, read, update, delete and field references for search, filter and sort. Relationship descriptors validate entity, field and cardinality references. Version one emits an empty relationship list because the templates do not enforce relationships. |
| Presentation and storage | `sage.pages` maps existing routes to hash navigation and applicable record entities. Existing `navigation`, `theme` and `storage = localStorage/v1` remain authoritative. Specialized pages such as catalog are not represented as generic CRUD editors. |
| Unsupported requirements | `sage.unsupported` accumulates recognized gap codes. Human-readable explanations flow through `limitations` to Studio and the generated README. A generic inferred editor is flagged. A change with no supported effect fails. |
| Provenance | `sage.provenance` stores the policy, planning contributor (`deterministic`, `ollama` or `openai-compatible`) and deterministic source generation for this version. Related agent reports have separate stage logs. Earlier releases retain their own provenance. |

The schema checks duplicate identifiers, dangling references and impossible Native remote provenance. The planner checks the saved description against the templates' actual page and field layout. The build now uses the same validated restore path as planning. It does not backfill historical rows. A valid unversioned release can be restored as-is and gains metadata on a subsequent versioned edit. Agent-generated releases retain their separate archive path.

## Changed files

Paths in the Java rows are relative to the existing `com/solaraith/backend/service` packages.

| Area | Files |
| --- | --- |
| Policy and dispatch | `GenerationPolicy.java`, `AiService.java`, `RemoteGenerationLimits.java` |
| Studio execution | `StudioService.java`, `StudioWorkflowExecutionService.java` |
| Node contract and restore | `backend/studio/sage.mjs`, `backend/studio/spec.mjs`, `backend/studio/build.mjs` |
| Java regression tests | `GenerationPolicyTest.java`, `StudioServiceTest.java`, `StudioCompilerTest.java` |
| Node and browser assertions | `backend/benchmarks/studio-spec.test.mjs`, `backend/benchmarks/project-deletion.mjs` |
| Documentation and results | `PHASE2A.md`, `PROGRESS.txt`, `backend/benchmarks/evidence/phase2a/` |

## Final isolated verification

**321 automated tests and acceptance checks passed.** The totals count the final runs once. No test failed, errored or was skipped. The earlier 248 and 251 backend results were intermediate runs.

| Check | Passed | Coverage |
| --- | ---: | --- |
| Maven unit tests | 240/240 | Includes seven policy tests, real template compilation without credentials, assisted planning, consent and restore |
| PostgreSQL integration tests | 12/12 | Disposable databases on port 55532, including authorization, retention and worker fencing |
| Node specification and compiler | 11/11 | Stable slots, constraints, legacy and v1 restore, tamper rejection, unsupported requests, strict proposals and relationship references |
| Phase 1 browser and API compatibility | 37/37 | Eight approvals, revisions, restart, consent, delivery ZIP, cancellation, historical releases and unchanged fixture ledger digest |
| Project deletion browser, API and database | 21/21 | Includes Native release deletion without usage creation, the interactive revision gate, conflict and retry, unrelated records, accounting and forced rollback |

The offline Maven package passed all 252 tests across 31 suites. All 200 compiled classes matched the packaged JAR byte for byte. Both explicit TypeScript no-emit checks and the isolated Vite production build passed with 2,304 modules. Vite reported that the temporary output directory was outside the repository and would not be emptied. Git whitespace checks passed.

**Restore rehearsal.** A separate temporary copy of `backend/studio` from the exact baseline commit generated a synthetic collection with the installed dependencies. The working tree compiler added a green dashboard, then restored the legacy and version-one releases independently. Both specifications and all 14 source files matched their respective originals. The Java regression also compared ZIP bytes for an unversioned fixture. This tests Studio release restore only. No database backup was restored.

**Policy review.** A nested call could have substituted the legacy policy inside a restricted worker. The final guard rejects nested workflows in Native and Hybrid. A virtual-thread regression exercises the inherited scope. The tests also cover a remote default with explicit consent and an operator allowlist, an off-host Ollama URL, cloud-labelled models, local transport failure and Hybrid revocation. No external inference or model download was used.

### Evidence and reproduction

- [Verification summary](backend/benchmarks/evidence/phase2a/verification.json) records SHA-256 values for all 13 changed source and test files, the JAR and frontend assets, per-suite Maven counts, selected test names, Node results and the two source restore comparisons.
- [Browser results](backend/benchmarks/evidence/phase2a/browser.json) records the check names from both final transcripts, approved stages, fixture ledger comparison and ZIP digest. It references the same JAR and the verification summary by SHA-256. Raw logs, environment values, account identifiers, screenshots, generated ZIPs and database files are excluded.

For an isolated repeat, use the [project deletion fixture commands](PROJECT_DELETION_FIX.md#isolated-verification-commands) from this checkout. Use a fresh `--fixture` cluster with migrations 001–004, the offline package including `StudioMigrationIT`, and the isolated frontend output. Run `node --test --test-reporter=tap backend/benchmarks/studio-spec.test.mjs` as well. The two invocations of `stage-review.mjs` use loopback ports 19531–19533 and a mock inference server. Never target a live database with the fixture scripts.

The sandbox initially blocked PostgreSQL shared memory, its private socket and Maven cache locks. The isolated commands succeeded with the necessary access. The test backend, preview, mock, browser and PostgreSQL cluster stopped. No listeners remained on the four fixture ports. The normal database, existing projects including TaskFlow Interactive, and live accounting were outside the test scope.

## Remaining limitations

Gap detection uses a small English vocabulary and simple negation handling. It can miss mixed requests or flag a mention that was only contextual. An empty list is not proof of complete requirement coverage. The extension documents current controls. It does not implement a general specification compiler, relationship enforcement or schema evolution. The versioned schema is specific to template releases. Interactive architecture revisions keep their current format.

The live checks verified one deterministic task application. They do not establish arbitrary application generation or complete SAGE integration across workflows. Automated provider tests used mocks, and the live Native run used no model. Real Ollama quality, external dispatch, provider billing and generated application deployment remain unverified. Accounting remains workflow-scoped. The archive retains historical usage and does not enforce a global provider quota. Restore compatibility still depends on the trusted template and dependency versions accepted by the compiler.

## Next milestone · Phase 2B — Approved Specification Integration

For Phase 2B, first define how an approved Architecture revision can carry the versioned specification and its digest. Then validate requirement coverage and stable edit semantics before letting the existing Frontend stage consume that approved input. Keep approval, cancellation, validation, delivery and deletion protections in the same workflow. This is a proposal only.
