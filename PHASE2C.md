# Phase 2C — SAGE capability registry

The baseline is `main` at `17b943ff4a2a2b1511c7808f37db45f28c5ffd9b`. The original and feedback builds were activated normally. The semantic validation update awaits normal activation and live verification.

## What changed

The original Studio planner already supplied record slots, navigation, browser persistence, templates and validation. Phase 2B added durable human approvals, a typed handoff graph and direct compilation of the approved specification. Its record controls derived field types from labels. For example, Priority was a text input in the approved single-collection task editor. The existing restore path checks source bytes against trusted templates, so editing those templates in place would invalidate older releases.

Phase 2C keeps that path intact. A new Native request can opt into a registered configuration. The same resolver, editor and tests serve all seven domains. Names and presets supply data only. Neither the compiler nor the browser chooses behavior from a domain name. No new database migration, workflow mode, agent, provider or package is required.

## Selecting and editing a collection

Choose **Native interactive · approved specification**. Enter `Preset: tasks` as the application requirements, or use another preset ID below. The exact phrases “Task management”, “Inventory management”, “Library management”, “Student management”, “Expense tracking”, “Contact management” and “Employee management” also select these drafts. Other plain language follows the existing bounded planner.

| Preset | Fields in order | Filters | Overview in addition to record count |
| --- | --- | --- | --- |
| `tasks` | Title, Description, Priority, Status, Due Date, Owner | Status, Priority | Counts by Status |
| `inventory` | Product name, Quantity, Price, Active | Active | Sum of Quantity |
| `library` | Title, Author, ISBN, Status | Status | Counts by Status |
| `students` | Student name, Course, Email, Status | Status | Counts by Status |
| `expenses` | Description, Amount, Date, Category | Category | Sum of Amount |
| `contacts` | Name, Email, Phone, Notes, Favorite | Favorite | Record count only |
| `employees` | Employee name, Department, Email, Phone, Status | Status | Counts by Status |

Task Priority offers Low, Medium and High, with Medium selected initially. Owner and multiline Description are optional. New inventory Product names require a Unicode letter. Quantity is a nonnegative integer. Price is nonnegative and Amount starts at 0.01. Expense Category offers Food, Travel, Housing and Other. These presets describe one list each. For instance, changing a book's status does not create a borrower or a loan relationship.

Use one change per line after a preset, or one change per **Request Changes** decision on Requirement or Architecture. For example, this request narrows task search and sets custom status choices.

```text
Preset: tasks
Search by Title, Owner
Set Status choices: Ready, Working, Done
Sort by Title, Due Date
Filter by Priority, Status
```

The review displays each field's type, required flag, limits, choices, defaults and custom error, plus the selected capabilities. To change an existing field, submit its complete definition under the existing ID and name. This example configures Owner in the tasks preset.

```text
Field: {"id":"records-0-f5","name":"Owner","required":false,"constraints":{"type":"text","minLength":3,"maxLength":20},"error":"Enter 3 to 20 characters for Owner."}
```

A new field takes the next slot. `Add a Notes field` appends a required text field. `Use navy` or `Use sidebar` changes presentation. `Configure: {"dashboard":{"count":true,"sum":"records-0-f1"}}` selects the inventory quantity summary. `Configure: {"filter":null}` removes filtering. The configurable keys are search, filter, sort, status, dashboard and navigation. A dependency must still resolve, so removing status also requires removing any dashboard grouping that depends on it.

A complete custom request uses `Registry:` followed by a JSON object containing `registryVersion` and `capabilities`, as shown in the raw Requirement document's `registry` property. Each entry has `id`, `version` and `config`. Invalid drafts expose diagnostics and cannot advance. Use `Replace requirements: Preset: inventory` to start over explicitly. An invalid Architecture edit fails the candidate and can be corrected with Request Changes.

## Registry and compatibility

Registry v1 uses capability version 1. Registered applications carry SAGE specification version 2 with generator `studio-templates/2` or `studio-templates/3` according to the approved fields. The capability list is ordered by the registry after validation. The resolver rejects unknown versions, unsupported entries, duplicate IDs, missing dependencies, unexpected configuration keys, incompatible controls and dangling references. It never supplies an omitted required capability. A preset is expanded once during drafting. Subsequent approvals and restores rely on the saved configuration.

| Capability | Required dependencies | Supported behavior |
| --- | --- | --- |
| `records` | None | One named collection |
| `validation` | records | Validate values and defaults |
| `forms` | validation | One to eight distinct fields in stable slots |
| `read` | records | List records |
| `create`, `update` | read, forms | Validate before saving |
| `delete` | read | Require confirmation |
| `storage` | records | Browser localStorage v1 |
| `navigation` | read | Top, sidebar or mobile navigation and a supported theme |
| `search` | read | Case-insensitive substring match on selected fields |
| `filter` | read | Combined exact matches on choices and booleans |
| `sort` | read | One selected sort key, ascending or descending, numeric comparison for numbers |
| `status` | update | Move directly between values of a required choice field |
| `dashboard` | read, plus status for grouping | Count all rows, optionally sum one numeric field or group by the configured status |

The first nine capabilities through navigation, counting create and update separately, form the required editor. The remaining five are optional. Entity `records-0` and field IDs `records-0-f0` through `records-0-f7` follow stable positions. The heading field is required. Other fields may be optional. Absence is distinct from false and zero.

| Field types | Runtime validation |
| --- | --- |
| text, multiline | Trimmed text, minimum and maximum length up to 2,000 characters. Only multiline accepts line breaks. |
| integer, decimal | Inclusive bounds within ±1 billion. Decimal values support at most two fractional digits. |
| date | Valid calendar date in YYYY-MM-DD format |
| boolean | Explicit Yes or No selection |
| email, phone | Length and basic syntax. Phone accepts 7–15 digits with common separators. |
| choice | Single selection from 2–12 distinct labels |

Defaults must match the field type and constraints. The shared value validator checks form submissions and stored rows. Invalid submissions show errors and leave stored data unchanged. The storage key includes the project and a digest of the collection name and field definitions. A changed layout starts a separate browser data set. No automatic migration or merging occurs.

## Approval, compilation and release

Requirement resolves the requested configuration for review. A digest of a v2 draft is added to the private typed handoff and checked on approval and when consuming dependencies. Architecture validates that draft, preserves field identity and records any reviewed edits. The existing revision references, scoped artifact hashes, approval receipts, cancellation fences and downstream invalidation remain in force.

Frontend receives the exact approved specification. It revalidates the complete projection against the saved capability configuration, including identity, routes, fields and deterministic provenance. It writes data to JSON and selects fixed source files. Arbitrary source, scripts, plugins and dependencies cannot be supplied through the registry. Backend and Database remain explicit deferrals. Testing rebuilds the same source and preview, including a Chrome check. Code Review also compares the embedded SAGE document. DevOps verifies the ZIP and preview before final approval. All eight decisions are still required.

Unversioned and SAGE v1 releases retain the prior compiler and templates. Restores use the selected release's original specification and validate the complete retained source tree. A Rules edit cannot replan a v2 release. Native continues to use deterministic handlers and the existing prohibition on remote inference. Hybrid authorization and Advanced execution are unchanged.

## Changed-file inventory

| Area | Files |
| --- | --- |
| Registry and review | `backend/studio/registry.mjs`, `presets.mjs`, `registry-review.mjs`, `native-review.mjs` |
| Studio integration | `backend/studio/spec.mjs`, `build.mjs`, `browser.mjs` |
| New trusted templates | `backend/studio/templates/RegistryApp.tsx`, `fields.ts`, `registry-storage.ts`, `registry-test.mjs`, `fields-v3.ts`, `letter-test.mjs` |
| Review service package | `NativeReviewStages.java`, `StageReviewService.java` |
| Dashboard | `src/components/dashboard/NewProject.tsx`, `StageReview.tsx` |
| Backend regression | `StudioCompilerTest.java` |
| Acceptance and contract tests | `backend/benchmarks/stage-review.mjs`, `registry-acceptance.mjs`, `registry.test.mjs` |
| Records | `PHASE2C.md`, `PROGRESS.txt`, `backend/benchmarks/evidence/phase2c/verification.json`, `backend/benchmarks/evidence/phase2c/browser.json` |

## Limits and operating notes

- The registry is a versioned list of trusted built-ins, with no dynamic code loading. It supports one collection, one to eight fields, a fixed set of controls and a limited set of declarative edits. Reordering or renaming existing field slots is unsupported.
- Status tracking changes a choice. It does not enforce a transition graph. The overview counts all records and supports one sum and one status breakdown. Decimal inputs allow two fractional digits. These browser demos do not provide financial accounting guarantees.
- Data is browser-local, subject to the browser and sandbox storage limits. Use synthetic data. There is no browser-data migration, multi-user synchronization, runtime relationship enforcement, generated API, external database or actual deployment.
- Natural-language parsing remains bounded. The explicit preset and configuration syntax avoids relying on domain inference. No real model quality measurement, global provider quota enforcement, general-purpose compiler expansion, SUI or SDE work is included.

## StockFlow Pro live verification · 16 December 2026

### User-confirmed normal run before hardening

The user reported successful Maven packaging, TypeScript and Vite production build, normal activation on the existing schema and Native interactive generation of StockFlow Pro v1.0. The application key is `a973ef3a-2ae9-4431-9259-bda4163a98c9`. The following history belongs to that live application.

1. **Requirement R1** used `Preset: inventory` to create Products with Product name, Quantity, Price and Active in slots f0–f3.
2. **R2** rejected “Add an optional text field named SKU to the Products collection. Preserve all existing fields, capabilities, validation rules, search, filtering, sorting, dashboard statistics and browser persistence.”
3. **R3** rejected “Add field: SKU, text, optional”. Both revisions reported “Unsupported change. Use a field definition, a configuration change or 'Search by Name'.” Neither form matches the deterministic revision grammar. The short `Add a Notes field` form creates required text only.
4. **R4** accepted this complete field definition.

```text
Field: {"id":"records-0-f4","name":"SKU","required":false,"constraints":{"type":"text","minLength":1,"maxLength":120}}
```

R4 cleared both unsupported and ambiguous diagnostics. Only the forms field list grew. The four original definitions, positions and constraints, all 13 capability IDs and versions, search, filter, sort, dashboard and persistence settings remained intact. SKU can be blank. When supplied it accepts 1–120 characters. Adding it does not expand the configured search list.

All eight human decisions completed in order — Requirement R4, Architecture, Frontend, Backend deferral, Database deferral, Testing, Code Review and DevOps final delivery. The user confirmed **13/13 StockFlow Pro runtime checks** and **8/8 historical TaskFlow Pro compatibility checks**. These 21 manual results are separate from automated counts. Individual manual observations beyond the reported results were not supplied.

The user reported identical aggregate PostgreSQL values before and after generation. The live ledger had 0 rows, 0 requests and 0 reserved tokens. The archive had 1 row, 3 requests and 49,152 reserved tokens. Additional recorded requests and reservations were both zero. These application totals do not establish provider-side global quota enforcement.

### Independent read-only archive inspection

The downloaded `StockFlow-Pro-v1.0.zip` passed `unzip -t` on all 13 files. The independently calculated SHA-256 matched the reported release digest.

| Item | SHA-256 |
| --- | --- |
| Downloaded ZIP | `9b361aa809131e55804105cfb007a2c181ce2542381cb82b745c24b831881532` |
| Approved specification, independently reconstructed | `27498ebc06d3c86a78e5cd30887d9b9c187c1f725df889d3d93879f319888c62` |

The exact inventory was `README.md`, `index.html`, `package.json`, `test.mjs`, `tsconfig.json`, `src/App.tsx`, `src/fields.ts`, `src/logic.ts`, `src/main.tsx`, `src/model.json`, `src/storage.ts`, `src/styles.css` and `src/theme.css`.

The ZIP embeds the SAGE document and runtime projection in `src/model.json`. The full approval envelope is absent. Inspection checked the key, name, layout digest, specification v2, registry v1, five field definitions and complete 13-capability configuration against inventory plus the approved SKU. Reconstructing the specification in memory from the embedded configuration, identity and reported purpose `Preset: inventory`, then hashing its compact JSON, matched the reported approval hash. No downloaded code was executed. Neither live project nor the normal database was accessed during this verification.

## Feedback hardening

The missing guidance made an existing optional-field feature difficult to discover. Native v2 Requirement and Architecture now show field IDs and a collapsible command guide. Copy an example or use **Insert** with empty feedback, edit the text and explicitly request changes. Insertion never overwrites existing text, submits or approves. The examples calculate the next slot, avoid name collisions and stop suggesting additions at eight fields. Each definition is an alternative for the current slot. Recheck the slot after adding a field.

The guide uses current field names for search, sort and eligible filters. Each list replaces its prior selection. Choice edits change constraints and can change the default. A command identical to the current configuration remains a rejected no-op. Unsupported syntax now gives a concrete command. Invalid drafts still block approval, preserve the prior registry and accept a later correction. This change keeps the existing grammar, dependency checks and historical v1 review path.

## Semantic field validation · 16 December 2026

### Reported live observation

The user activated the 421-check feedback build and verified guidance, actionable diagnostics, optional SKU insertion, recovery and dynamic field IDs. At Frontend review, Inventory Revision Test accepted `44` and `345` as Product name. Its approved required text field restricted length to 1–120 characters. Those strings satisfied the historical contract. A custom message alone cannot add a validation condition. The semantic change below has only been tested in isolation.

### Contract and generator selection

Only single-line `text` accepts the optional boolean `constraints.requireLetter`. Other field types reject that property, even when false. Unknown properties, arbitrary patterns and non-boolean settings are rejected. Only the new inventory preset enables it on Product name. The validator reads the constraint independently of the label. SKU still accepts blank, numeric and mixed identifiers, including leading zeros.

The shared v3 validator checks requiredness, whitespace, length and single-line rules before testing nonempty flagged values with `/\p{L}/u`. The editor trims input first. Empty required input reports “Product name is required.” A missing letter reports “Product name must contain at least one letter.” Explicit field errors still take precedence. Unicode letters can occur anywhere alongside numbers, spaces and punctuation. A single letter suffices. The rule does not assess whether a name is meaningful. Existing length checks use JavaScript string length.

| Approved fields | Generator | Representation |
| --- | --- | --- |
| Historical SAGE v1 | `studio-templates/1` | Existing planner and templates |
| Registry fields with no enabled letter rule | `studio-templates/2` | Absent stays absent. Explicit false stays false and permits numeric text. |
| At least one enabled rule | `studio-templates/3` | Versioned `fields-v3.ts` emitted as `src/fields.ts`, with additional generated tests |

SAGE specification v2, registry v1 and capability IDs and versions remain unchanged for registered apps. Generator identity is derived from validated fields when constructing the canonical contract. An incompatible generator, altered field projection or inconsistent approved digest fails validation. The compiler selects trusted files only after approval validation. Restoration still requires exact source equality. The v3 test extends the unchanged registry test. Historical source files and already approved drafts are never rewritten by preset changes.

The form, default validation and browser storage all use the same semantic predicate. Creation and editing stop before saving invalid values. Storage rejects invalid writes and checks all persisted rows. One invalid row makes the entire collection load empty without rewriting that snapshot. A subsequent valid save can replace that invalid collection. This behavior predates the change.

Changing a field definition changes the specification digest and layout SHA-256 over the collection name and full field definitions. Even explicit false can change these hashes compared with omission. The project and layout identify the app storage key. The Native preview also scopes snapshots by revision. New scopes start separately and do not migrate or delete original records. Reopening Requirement also changes its digest and supersedes dependent candidates.

### Explicit revision of Inventory Revision Test after approval

Leave the current Frontend candidate waiting until the matching semantic build has been activated and a live revision authorized. Use the existing project, open Stage review and select the approved **Requirement R3**. Verify Product name is f0, with the original 1–120 limits. Confirm that Architecture holds no separate changes that would need to be reapplied after Requirement reopening.

Use **Insert field with letter rule** in the command guide or paste the following into empty Stage feedback.

```text
Field: {"id":"records-0-f0","name":"Product name","required":true,"constraints":{"type":"text","minLength":1,"maxLength":120,"requireLetter":true}}
```

1. Choose **Review reopen impact**. Inspect the affected Architecture, Frontend and artifact list. Use **Confirm reopening** only if the impact matches the intended project and revision.
2. Review Requirement R4. Check Product name, unchanged Quantity, Price, Active and optional SKU, stable f0–f4 IDs, 13 capabilities and empty diagnostics. Approve only after review.
3. Review the new Architecture for the same rule, generator `studio-templates/3` and a new specification digest. Approve it to produce a new Frontend candidate.
4. Test numeric and punctuation rejection, international names, numeric and blank SKU, rejected edits, persistence and the dashboard. Expect a fresh preview storage scope. Continue the remaining approval gates explicitly.
5. To remove the rule later, supply the complete definition with the same name and ID and omit `requireLetter`. Preserve any existing default or custom error. Editing an approved stage requires another impact review.

## Activating the semantic build

Use a coordinated local rollout after approval. Workers read scripts from the tooling root at execution time. Keep the JAR, dashboard and Studio tree matched, and avoid mixed versions.

1. Confirm the normal schema is already through migration 004. No SQL or dependency installation is needed. Use Java 21, Node with TypeScript stripping (tested with 25.8.0), Chrome and the existing Maven and npm caches. Drain review work and stop the old application processes during the approved change window. Preserve the previous matching build and Studio scripts for rollback.
2. From the repository root, use the normal private database and JWT environment. Keep provider keys unset and disable both remote and mock inference. Build and launch the backend with matching external Studio scripts and templates. The packaging command skips a repeat test run.

```bash
export SOLARAITH_STAGE_REVIEWS=true SOLARAITH_WEBSITE_TOOLING_ROOT="$PWD"
export SOLARAITH_REMOTE_ENABLED=false SOLARAITH_MOCK_INFERENCE=false
export JPA_DDL_AUTO=validate CORS_ALLOWED_ORIGINS=http://localhost:5173
(cd backend && mvn -o -DskipTests package) &&
  java -jar backend/target/backend-0.0.1-SNAPSHOT.jar --server.address=127.0.0.1 --server.port=8080
```

3. In a second terminal at the root, build and serve the normal local dashboard. Do not reuse the isolated assets with their test API URL.

```bash
export VITE_API_BASE_URL=http://localhost:8080/api
npm run build && npm run dev -- --host localhost --port 5173 --strictPort
```

4. Hard-refresh the dashboard. In a **new disposable** Native interactive project, enter `Preset: inventory`. Verify the letter rule, insert optional SKU, check f4 and 13 capabilities, and confirm v3 at Architecture. Test numeric rejection, valid Unicode names, editing and reload. Check unchanged accounting. Leave StockFlow Pro and TaskFlow Pro untouched. Follow the separate R3 procedure only after authorization.
5. If rollback is needed, drain workers and revert the dashboard, JAR and tooling together to the prior compatible Phase 2C set. Preserve saved revisions and releases. Keep v3 work paused on older workers. They cannot compile or restore the new contract.

## Isolated verification on 16 December 2026

The first isolated run on 15 December passed 413 checks. Feedback hardening added two Node tests and six registry acceptance checks for 421 passes on 16 December. Semantic validation adds a Java compiler test, eight Node tests and eight registry acceptance checks. These runs overlap. Only the final run is counted below.

The fixture used a new private PostgreSQL cluster on 55532, database `phase1_test`, and the existing migrations 001–004. Only disposable users and projects were used. The packaged backend, Vite preview and rejecting listener or loopback fixture used ports 19531, 19532 and 19533. The normal database and services on 8080 and 5173 were outside the test scope.

### Verification procedure

1. Use the Phase 2B [disposable fixture setup](PHASE2B.md#reproducing-verification-on-disposable-fixtures) with the installed dependencies. Bootstrap from an existing packaged JAR. Apply 004 only to the newly created private cluster after the setup script finishes 003.
2. From `backend/`, use `mvn -o package '-Dtest=*Test,StudioMigrationIT' -Dsolaraith.test.review-cluster=true` with `solaraith.test.website-tooling` set to the repository root and `PHASE2A_TEST_PASSWORD` supplied from the private fixture. No secrets belong in retained evidence.
3. Run `node --test --test-reporter=tap backend/benchmarks/studio-spec.test.mjs backend/benchmarks/native-review.test.mjs backend/benchmarks/registry.test.mjs`. Check both TypeScript projects with `--noEmit --incremental false`. Run the production frontend build with the isolated API base URL and the fixture's `web` output directory.
4. Run `node backend/benchmarks/stage-review.mjs "$fixture" --registry`, then run the same harness with `--native`, without a flag and with `--deletion`, one at a time. Stop only the disposable cluster after the runs finish.

### Registry browser and API checks

All seven presets ran through the eight existing decisions. The harness compared the approved architecture reference and digest, compiled model, reviewed source and release specification, and checked each downloaded ZIP against its delivery digest. Chrome exercised two records per preset, required fields, search, filtering, ascending and descending sort, editing, deletion, reload and overview counts. Testing also ran the trusted compiler's own browser check.

- Tasks demonstrated Low, Medium and High with Medium selected, a date control, multiline Description, Owner text input, completion tracking, a custom length error and a narrower search approved at Architecture R2. The initial attempt to filter text was blocked and corrected at Requirement R2. The released task application restored with the same specification, source and ZIP.
- Inventory replayed both exact rejected commands in Chrome. Each retained the full registry, disabled approval and returned HTTP 409 for direct approval. R4 used the inserted optional field command and restored approval. The browser exercised a blank SKU, edited the value and confirmed persistence after reload. The architecture carried all 13 capabilities and offered the next free slot f5. The Node tests also cover duplicate example names, the eight-field limit, full definition equality, architecture validation and length boundaries.
- In a separate synthetic R3 scenario, Chrome created a numeric product under v2, inserted the complete letter rule and confirmed reopening. The prior Architecture and Frontend were superseded and stale approval was rejected. Both summaries showed the new requirement. The new v3 candidate used a distinct layout and preview storage key. The v2 snapshot survived unchanged. A mixed invalid snapshot loaded empty without rewriting either snapshot. A separate Node check called storage save directly and confirmed a failed write preserved earlier valid records.
- Chrome rejected numeric, decimal, punctuation, Unicode digit and emoji-only names, displayed the expected inline message and showed zero dashboard records. It retained a Japanese product name and SKU `00123` after reload. Invalid edits preserved the saved record, then a corrected edit and alphanumeric SKU persisted. Node also checked all requested examples, optional and required blanks, custom errors, length priority and invalid defaults.
- Inventory rejected fractional quantity and negative price. The browser verified numeric order and total quantity. Expenses rejected zero amount, exercised category choices and filtering, and checked the decimal total.
- Library used changed status values. Students and employees exercised their status controls and counts. Contacts tested email and phone rejection, multiline input and boolean filtering. These are functional browser checks on synthetic examples.
- Both Native runs use a rejecting loopback endpoint without model credentials. The compatibility harness uses loopback mock inference where needed. No live inference or downloaded model was involved.

### Historical restoration

Before changing the validator, a separate synthetic inventory was compiled with optional SKU and left waiting at Frontend on the private cluster. After the upgrade the identical pending revision advanced through Backend and Database deferrals. Testing rebuilt its exact source and preview, passed Chrome, retained its approved digest and was approved. Code Review then became available. This cross-build comparison is separate from the suite count.

The original Rules and Native v1 fixtures from 15 December and the pre-change v2 inventory fixture restored with identical specification JSON, complete source bytes and ZIP SHA-256. ZIP comparisons used `StudioCompiler.archive` before and after the code change. The first two fixtures also matched their previous built HTML, JavaScript and CSS fingerprints. Historical Native Priority remained text. These are synthetic artifacts.

| Historical fixture | Files | Identical ZIP SHA-256 before and after |
| --- | ---: | --- |
| Rules | 14 | `b3b7260a033364a9033a4d1a0620f3a1956dc1c09bdc5f2a8c442b7556e8b11a` |
| SAGE v1 | 14 | `fb9c68a68659bbff87110da211bb44a55c97dd67116de6650884baef7ab0e40e` |
| Unflagged SAGE v2 inventory | 13 | `87d7e7d20bdf17fa0c84fe6eeee015efb8c0c7750d7959500e695c65203bbb37` |

All ten pre-existing template files retained their SHA-256 values. A read-only recheck of the live StockFlow Pro download matched the recorded archive hash, all 13 CRC checks and all six template-sourced files against the frozen v2 inputs. No downloaded code was executed. The new v3 synthetic release also restored with identical approved specification, source and ZIP. The compiler test rejected both a substituted legacy validator and a downgraded generator tag.

### Final results

| Suite | Passed | Failed or errored | Skipped |
| --- | ---: | ---: | ---: |
| Maven excluding PostgreSQL integration | 243 | 0 | 0 |
| PostgreSQL integration | 12 | 0 | 0 |
| Node specification, compiler and registry | 49 | 0 | 0 |
| Registry browser and API acceptance | 49 | 0 | 0 |
| Phase 2B Native acceptance | 27 | 0 | 0 |
| Phase 1 compatibility | 37 | 0 | 0 |
| Transactional project deletion | 21 | 0 | 0 |
| **Total** | **438** | **0** | **0** |

Node covered 11 specification and compiler tests, nine Native review tests and 29 registry tests. No manual checks, build steps, archive inspection or separate historical restore comparisons are included in the suite total. Offline Maven packaging succeeded in 45.357 seconds across 31 suites. All 202 compiled classes matched the tested JAR. Both TypeScript projects passed and Vite transformed 2,304 modules in 754 ms. Oxlint succeeded with the same 15 empty-file warnings as before hardening, all outside the changed files.

The registry and Phase 2B Native runs each recorded zero calls to the rejecting inference listener. Live and archived accounting fingerprints in the isolated database matched before and after each run. The Phase 1 mock preserved its live ledger fingerprint. Deletion tests verified retention of disposable usage, transactional rollback, owner isolation and unrelated records. This does not establish global provider quota enforcement.

[Verification evidence](backend/benchmarks/evidence/phase2c/verification.json) records suite totals, Node test names, historical comparisons and SHA-256 hashes of the 21 implementation and test files, JAR, isolated frontend assets and browser evidence file. It retains the two prior totals, hashes of the changed files at each step, ten frozen template hashes and the cross-build comparison. [Browser evidence](backend/benchmarks/evidence/phase2c/browser.json) records the test names, results, accounting checks and specification and archive digests per preset. The evidence excludes credentials, private fixture configuration, database dumps, screenshots, generated ZIPs and raw logs.

The SHA-256 of the prior 421-check verification manifest was `b909417daa8ead49681042836b7e5c62e3c29684f9adca820f0f2b2540e7222f`. Its browser evidence digest was `ffb70aa455c75cb65ef86d3eb9a89ae0cc7f75946d54c09b0a3f0026ae13fee1`. The prior digests are retained in the new verification manifest. The live release hashes are recorded separately above.

The semantic run's verification manifest SHA-256 is `5fed33b3afb05f1c2c152a117c9b2aded37c6f1b35c326ee009832f63c2f22ed`. The browser evidence SHA-256 is `267ea38d8557cb2716c29cf801c1c6ed3798d1f073cd007c61c6cd614c689ffd`.

The isolated backend, browser, preview, inference fixture and PostgreSQL stopped. Ports 55532 and 19531–19533 had no remaining listeners. Hardening did not restart the normal services, access the normal database, reset accounting, install dependencies, download models, commit or push. Phase 2D, SUI and SDE have not started.
