# Interactive AI Frontend reliability

17 December 2026 · Maintenance on main at `17b943ff4a2a2b1511c7808f37db45f28c5ffd9b`, including the uncommitted Phase 2C tree. The user reported normal activation of the Phase 2C semantic update. This maintenance change has had isolated verification only. Real local generation and normal activation require separate approval.

## Why the old workflow failed

[Phase 1](PHASE1.md#known-limitations) recorded the same Frontend error with local llama3.2. Earlier successful interactive automation supplied a known good full module. Other successes with different providers or Native templates did not establish a local baseline. The old full-file validator rejected both source beginning with markup and source lacking an import/export marker with the same HTML diagnostic. A missing export could therefore produce that message. The original failed response, per-attempt metadata and workflow identity for the reported two attempts and 573 tokens were unavailable. Those totals could have reflected only prior successful stages. No specific model response or new Phase 2C regression was established.

The old prompt asked for a complete source string and targeted 4,500 tokens against a default 2,600-token output allowance. Generic repair guidance asked for a complete file. The shared WEBSITE route also serves automatic agents and assisted Studio planning. The change is scoped to the reviewed AI Frontend handoff. Native continues through NativeReviewStages. Automatic AI retains full-source checkpoints and Rules retains the Studio compiler.

## Contract and trust boundary

[ReviewStageRunner](backend/src/main/java/com/solaraith/backend/service/ReviewStageRunner.java) checks that the approved Requirement data matches the copy in the approved Architecture output. It passes the project prompt, current stage feedback, whole approved design including the requirements, and previous validated App source when available. Earlier feedback, input identities and digests remain in the revision graph. The full history is not pasted into every model request.

[InteractiveComponent](backend/src/main/java/com/solaraith/backend/service/InteractiveComponent.java) accepts one strict JSON object. The following is a small valid shape for a click counter. Application behavior must come from the model.

```json
{"hooks":["useState"],"body":"const [n,setN]=useState(0); return <main className=\"app\"><button data-testid=\"primary-action\" onClick={()=>setN(n+1)}>Count {n}</button></main>;"}
```

- Exactly two properties. Reject trailing data, duplicate keys, unknown keys, empty bodies, fences, documents, missing direct returns and incomplete implementations. Supported hooks are useState, useReducer, useMemo, useEffect, useCallback and useRef. Require unique declarations, actual use and a top-level state or reducer call.
- [CompilerGuidedGeneration.react](backend/src/main/java/com/solaraith/backend/service/CompilerGuidedGeneration.java) supplies a static React import and the default App wrapper. The model supplies typed data, state, operations, validation, persistence, derived values, event handlers and rendering. No deterministic replacement logic or provider switching occurs.
- [WorkflowArtifactService](backend/src/main/java/com/solaraith/backend/service/WorkflowArtifactService.java) retains existing source, dependency, metadata, scaffold and CSS checks. The [TypeScript compiler pass](backend/studio/check-component.cjs) parses the assembled TSX before execution. It requires exactly the import and one App declaration ending at the trusted closing brace, a direct final JSX return, actual hook calls and interactive controls. It rejects escape attempts, compiler references, unsafe globals and embedded content. Existing mandatory strict TypeScript and production Vite checks run in temporary workspaces. No generated scripts run as Node tools.
- [Chrome](backend/studio/website-test.mjs) checks load, overflow at 1440, 768 and 390 pixels, search when mentioned, a primary click with visible change, reload and runtime errors before Frontend can be reviewed. It serves only built assets through the restricted browser context. Testing repeats checks against the approved source and compares preview bytes. Backend and Database still require individual deferral acknowledgements. Code Review and DevOps approvals remain required before publishing the verified ZIP. Deployment is deferred.
- The candidate and release specification record implementation, trusted scaffold and styling provenance. Mock mode is labeled separately. The existing inferredFiles entries identify files with inferred content, including the assembled App. Validation metadata records compiler, bundle and Chrome success. Older releases require no additional metadata.
- These checks cannot establish arbitrary behavior from natural language. Necessary checks for requested localStorage, CRUD controls, validation, filtering, sorting and selected totals use bounded indicators. Unusual wording, negation or alternative implementations can cause false positives or omissions. A valid bundle may still implement a feature incorrectly. Review the actual acceptance criteria at Frontend and Testing. Reject incomplete work, revise or narrow the approved scope. Static checks and browser isolation are defense in depth, not a general JavaScript security proof.

## Budget and corrections

The provider is still WEBSITE. Local interactive Frontend can override `APP_GENERATION_INTERACTIVE_MODEL`, `_CONTEXT`, `_MAX_OUTPUT`, `_TEMPERATURE` and `_TIMEOUT` under the same prefix. Other consumers keep their settings. Local defaults remain inherited, normally llama3.2, 8192 context, 2600 output, 0.2 temperature and 90 seconds. `APP_GENERATION_INTERACTIVE_DETERMINISTIC_STYLING=true` opts into local CSS for this path. If omitted, it inherits the existing website styling setting. AI styling uses its own strict single-source schema.

Each request subtracts the UTF-8 byte lengths of the full prompt including any prior source and correction, a schema size estimate and 320 units for framing from context. The prompt and provider receive the smaller of that remaining allowance, configured output and 4096 for App or 3500 for CSS. Below 512, dispatch stops with a context diagnostic. No approved content is shortened. This is a conservative estimate without a model tokenizer. Long revisions may need a larger context or a narrower approved scope. The remote transport still checks its serialized payload and reserves the configured context plus actual output limit.

One shared retry loop applies the existing website attempt setting, clamped to one or two per file. The CSS allowance spans App retries. Diagnostics distinguish invalid JSON, duplicate properties, fences, HTML, bare JSX, hooks, dependencies, escaping App, missing return, missing behavior, strict TS, bundling and browser checks. Compiler feedback retains a code and position when available, with a bounded hint. Browser feedback names the failed trusted check. Output limits include length, max_tokens and max_output_tokens. Corrections keep the JSON contract and ask for less repetition while retaining all behavior. Exhaustion leaves a failed revision without approvable output. A new explicit retry has its own UUID and does not erase the previous report.

## Usage and recovery

[ReviewUsage](backend/src/main/java/com/solaraith/backend/service/ReviewUsage.java) uses the existing agent_logs primary key and versioned application_builds row. No migration is required.

1. A provider callback runs after the local generation lock or remote authorization and reservation, immediately before the client call. In an independent transaction, a conditional running-build update and unique log insert record the dispatch. The ID derives from revision UUID, artifact path and ordinal. A duplicate fails and rolls back its increment. Prompt rejection, compiler runs and browser checks do not spend dispatches.
2. Returned metadata settles the dispatch once, guarded by the unset generation duration and the build lock. Missing token fields stay null. The aggregate adds only known values. Rejected source, compiler failures, subsequent attempts and cancellation retain available usage. Late settlement cannot write output. The publication transaction still checks current revision, status, inputs and digests. It no longer adds provider totals a second time.
3. Task linkage and log messages identify stage, revision, provider, path, ordinal, model, limits, safe failure class, available usage, finish and duration. Transport failures report elapsed time where available. No full rejected source or prompts are stored in these diagnostics. An interrupted dispatch remains recorded, with unknown usage if its response was never durably observed. Restart marks interrupted work failed and requires an explicit retry. This does not recover historical missing usage.
4. The database and a model service cannot commit atomically. A crash between the committed dispatch marker and transport can record an attempt without a completed send. A crash before settlement can lose the response metadata. The count is of application-level provider calls, not proof of underlying HTTP deliveries. Exact crash-proof provider reconciliation requires provider-side receipts and is outside this change. The remote ledger remains authoritative for workflow reservations, with no new global quota claim, reset or bypass.

## Controlled local benchmark, awaiting approval

The [trial wrapper](backend/benchmarks/interactive-ollama.sh) runs the [explicit Maven trial](backend/src/test/java/com/solaraith/backend/service/InteractiveOllamaBenchmark.java) outside the normal suite. It uses a synthetic fixed brief for the Frontend step, the existing full-source or reviewed component implementation, the same local styling, and a [functional browser runner](backend/benchmarks/interactive-behavior.mjs). It does not use a database or create projects. This comparison isolates Frontend generation. A later end-to-end check with human-approved model-written upstream reports is still necessary.

Use only installed local models with the existing local Ollama endpoint on 127.0.0.1 port 11434. Do not enable cloud inference. Run one command at a time from the repository root, only after authorization. Each trial uses a maximum of two attempts, context 8192, output ceiling 4096, temperature 0.1 and timeout 180 seconds per call. The full-source arm retains its old prompt. Traces go into a new private temporary directory. The wrapper samples macOS memory pressure and swap every three seconds. Inspect result.json and memory.log after each command. The Maven exit status alone does not mean the application passed.

```bash
trial() { SOLARAITH_ALLOW_LOCAL_TRIAL=YES bash backend/benchmarks/interactive-ollama.sh "$@"; }
trial llama3.2 full tasks
trial llama3.2 guided tasks
trial qwen2.5-coder:3b full tasks
trial qwen2.5-coder:3b guided tasks
trial qwen2.5-coder:1.5b full tasks
trial qwen2.5-coder:1.5b guided tasks
```

After a stable smoke comparison, repeat each pair with the final argument replaced by inventory, contacts, expenses and library. For example, run `trial qwen2.5-coder:3b full inventory` followed by `trial qwen2.5-coder:3b guided inventory`. Only expand stable pairs to three trials per scenario, alternate arm order and report cold versus warm starts separately. Keep normal services untouched. On an 8 GB laptop, pause if free memory falls below 15%, swap increases by 512 MiB from the trial baseline, Chrome or the model exits unexpectedly, or a timeout occurs. Stop expansion for repeated failures of the same class, any unexpected network activity, missing model, or nonresponsive system. Never auto-pull or switch models.

| Scenario | Required behavior beyond common checks |
| --- | --- |
| tasks | Title and Done checkbox. Edit to completed and count completed tasks. |
| inventory | Product name and integer Quantity. Reject −1, change 3 to 5 and show the quantity sum. |
| contacts | Name and email. Reject malformed email, edit the address and count contacts. |
| expenses | Description and positive amount. Reject zero, change 4 to 8 and sum amounts. |
| library | Title and Borrowed checkbox. Edit to borrowed and count borrowed books. |

Start empty, reject a missing first field, create Zeta, edit to Alpha, reload, confirm both values and total, search for the old and new values, delete and reload to zero. Each case uses fixed test identifiers, which impose an extra contract and can cause a functional failure even when an alternate UI works. Record first-attempt and recovered functional success, source, TS and bundle acceptance, browser behavior, token metadata, elapsed time, pressure, swap and failure categories. Treat missing measurements as unknown. The full-source arm has coarser diagnostics and its original retry boundary. Use the same final browser checks in both arms. Do not choose a production default from mock results.

## Proposed activation after separate approval

Complete real trials and an isolated live review first. Drain workers, retain the matching previous Phase 2C JAR, dashboard and tooling for rollback, and avoid mixed versions. Use the existing private database and signing configuration with schema through 004. No SQL or installation is needed. Keep external credentials unset. Use an approved maintenance window and a fresh loopback launch environment. From the repository root the proposed backend commands are

```bash
export SOLARAITH_STAGE_REVIEWS=true SOLARAITH_STUDIO_ORCHESTRATION_ENABLED=true
export SOLARAITH_WEBSITE_TOOLING_ROOT="$PWD" SOLARAITH_REMOTE_ENABLED=false SOLARAITH_MOCK_INFERENCE=false
export JPA_DDL_AUTO=validate CORS_ALLOWED_ORIGINS=http://localhost:5173
(cd backend && mvn -o -DskipTests package) &&
  java -jar backend/target/backend-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1 --server.port=8080
```

This packaging command skips a repeat suite. Keep the current model configuration unless separately approved. In a second terminal use the normal API origin.

```bash
export VITE_API_BASE_URL=http://localhost:8080/api
npm run build && npm run dev -- --host localhost --port 5173 --strictPort
```

Use only new disposable workspaces for verification. Confirm original AI and Native paths independently, provenance, one explicit feedback revision, counts including failed attempts, review gates, source and ZIP. Verify unchanged remote accounting and historical release availability. Roll back the coordinated application and tooling if needed, without modifying stored work or accounting.

## Automated verification

The [verification manifest](backend/benchmarks/evidence/interactive-ai/verification.json) and [browser results](backend/benchmarks/evidence/interactive-ai/browser.json) retain sanitized automated evidence. The original [Phase 2C evidence](backend/benchmarks/evidence/phase2c/verification.json) and [Phase 2C document](PHASE2C.md) remain unchanged. The two overlapping implementation and harness paths are StageReviewService.java and stage-review.mjs. Their original hashes are retained separately. PROGRESS.txt is append-only.

| Final suite | Baseline | Passed | Added |
| --- | ---: | ---: | ---: |
| Maven unit and compiler tests | 243 | 280 | 37 |
| PostgreSQL integration | 12 | 13 | 1 |
| Node specification, compiler and registry | 49 | 49 | 0 |
| Registry browser and API | 49 | 49 | 0 |
| Native Phase 2B | 27 | 27 | 0 |
| Interactive Phase 1 | 37 | 42 | 5 |
| Project deletion | 21 | 21 | 0 |
| **Total** | **438** | **481** | **43** |

Zero failures, errors or skips on the final run. The 37 added Maven unit and compiler cases include 33 component and recovery cases, three version-specific restores and one mocked remote reservation test. A preliminary Mockito test used nested stubbing and failed during setup. It was corrected and the entire suite rerun. Intermediate runs, builds, checksum comparisons, benchmark guard checks and manual results are excluded from the total.

- The isolated 55532 PostgreSQL fixture and loopback services on 19531–19533 exercised real approvals, feedback, supersession, rejection, cross-owner access, explicit retry, cancellation after dispatch, worker death, resume, individual deferrals and reviewed ZIP delivery. Mocks supplied application-specific TaskFlow, library and inventory behavior. The inventory response also passed the functional benchmark driver. Automatic AI used controlled full-source responses. Existing Rules, remote policy and reservation checks passed. Both Native suites observed zero inference calls and unchanged ledger and archive fingerprints. No normal database, projects or services were used.
- Version-pinned synthetic generator 1, 2 and 3 releases restored with equal specifications, every source byte and ZIP bytes. All ten frozen templates matched Phase 2C digests. The retained seven-file Phase 1 TaskFlow ZIP also reproduced byte for byte using StudioCompiler.archive, as did the new interactive and Native ZIPs. This used source entries as data only. The old temporary Phase 2A and 2B fixtures from the earlier campaign were unavailable. Their historical comparison remains in the prior evidence. No claim is made about live projects or downloaded app execution.
- Offline Maven packaging passed in 1 minute 31 seconds. All 210 compiled classes and the application configuration matched the JAR. Both dashboard TypeScript projects passed. Production Vite transformed 2,304 modules in 513 ms. All six output asset hashes matched Phase 2C. Oxlint reported no errors and 15 existing empty-file warnings outside the changes. The isolated database and test services were shut down. Git diff and untracked whitespace checks passed. No credentials, database dumps, private prompts, screenshots, generated apps or raw logs are included in the new evidence.
- Verification used the existing offline tools. The full Maven command selected `*Test,StudioMigrationIT` with the review-cluster flag, trusted tooling root and an isolated fixture password. Node ran studio-spec.test.mjs, native-review.test.mjs and registry.test.mjs. The stage-review.mjs harness ran with no flag, then --deletion, --native and --registry. The real-model trial is excluded from normal test discovery and has an explicit opt-in guard. The dashboard used a dedicated output directory and test-only API origin.

## Temporary local capture for a disposable workflow

The reviewed Frontend contract also accepts a conventional module inside the JSON `body`. The TypeScript parser accepts allowlisted React imports and one synchronous, parameterless `function App`, exported inline or via `export default App`. Put helpers and application state inside App. The trusted compiler reconstructs the imports and component declaration. Use a marked button with `onClick` or a marked submit control inside a form with `onSubmit`. Both options still have to change visible text during the Chrome click check.

Capture is disabled by default. Use synthetic requirements and a disposable workflow on a local development backend. A rejected response can contain private app text. Keep captures local and inspect them only as text.

Create an empty private directory and set the workflow UUID from the disposable project's details. Restart the local backend using your usual application configuration, with the two JVM properties before `-jar`. For example, from the repository root use

```bash
capture_dir="$(mktemp -d "${TMPDIR:-/tmp}/solaraith-rejections.XXXXXXXX")"
chmod 700 "$capture_dir"
capture_workflow='replace-with-disposable-workflow-uuid'
(cd backend && mvn -o -DskipTests package) &&
java "-Dsolaraith.interactive.capture-workflow=$capture_workflow" \
  "-Dsolaraith.interactive.capture-directory=$capture_dir" \
  -jar backend/target/backend-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1 --server.port=8080
```

The backend stores at most four rejected Ollama App responses, each at most 32 KiB, in `rejected-1.txt` through `rejected-4.txt`. Oversized responses are skipped. Slots use exclusive creation and mode 0600. There is no HTTP endpoint, database storage, or log output for captures. Use `ls -l "$capture_dir"` to list them and a local text editor or `less "$capture_dir/rejected-1.txt"` to inspect the first response. Treat the files as untrusted data. To turn capture off, restart without both properties. Delete the captures when done using `rm -i "$capture_dir"/rejected-{1,2,3,4}.txt` and `rmdir "$capture_dir"`. The files persist until deleted.
