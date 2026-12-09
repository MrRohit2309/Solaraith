# Solaraith

Solaraith is an autonomous AI software development team that turns a product request into a versioned website. The recommended dashboard mode is AI Agent Development. Rule-Based Studio remains available for offline prototypes.

## Architecture

| Layer | Technology and responsibility |
|---|---|
| Dashboard | React, TypeScript, Vite, and Tailwind CSS. Project and workflow management, stage status, source viewer, ZIP export, and sandboxed preview. |
| API and orchestration | Java 21 or later, Spring Boot, Spring Security, JWT, Spring AI, and a workflow executor. |
| Persistence | PostgreSQL stores projects, tasks, source artifacts, checkpoint fingerprints, revisions, diagnostics, and compiled previews. |
| Generation | Ollama for local models and an optional OpenAI-compatible adapter for separately approved remote workflows, including Gemini. |
| Validation | Structured output validation, strict TypeScript checking, Vite production builds, and artifact validation before persistence. |

### How the team builds a browser application

| Agents | Engineering work |
|---|---|
| Requirement and Architecture | Analyze the request and pass structured acceptance criteria, component design, navigation, state and data flow to the Frontend Agent. |
| Frontend | Reads the verified requirements and architecture and uses the existing website provider pipeline to generate App.tsx. The stylesheet can be inferred or generated locally. Scaffolding is deterministic. |
| Backend and Database | Both stages explicitly defer before inference for browser-only applications. PostgreSQL stores Solaraith's own releases and workflow records. |
| Testing | Validates imports and source, runs strict TypeScript and Vite, then exercises a visible interaction, search when requested, reload and three viewport widths in Chrome. Individual applications still need domain-specific acceptance tests. |
| Code Review | Reviews actual source, requirements, architecture and test results. An invalid response or a verdict other than APPROVE blocks the release. Model review can miss defects. |
| DevOps | Verifies source hashes, configuration and ZIP contents and prepares the preview. Cloud deployment is deferred. |

AI Agent Development uses one STUDIO workflow with eight persisted tasks and nine typed artifacts. A failed inference never switches over to the rule-based compiler. The source viewer, preview, archive and modifications share one release identity. Restoring a published AI version copies its saved snapshot without inference. FULL_STACK and legacy FRONTEND_FIRST remain available.

## Run locally

Install Node.js 24 or newer, Java 21 or later, Maven and PostgreSQL. AI Agent Development requires Chrome and a configured inference provider. Install Ollama for stages assigned to local models. From the repository root:

```sh
npm ci
npm run dev
```

Use the existing PostgreSQL database named `solaraith_db` owned by the application’s local database role. In a separate backend terminal, configure the following environment variables through your shell or local secret manager.

| Variable | Local example or purpose |
|---|---|
| `DB_URL` | `jdbc:postgresql://localhost:5432/solaraith_db` |
| `DB_USERNAME` | Your local application database role |
| `DB_PASSWORD` | The password for that database role, supplied privately |
| `JWT_SECRET` | A strong, locally provisioned signing secret |
| `CORS_ALLOWED_ORIGINS` | `http://localhost:5173` |
| `OLLAMA_BASE_URL` | `http://localhost:11434` |
| `OLLAMA_MODEL` | `llama3.2` by default, or another installed model |
| `SOLARAITH_WEBSITE_TOOLING_ROOT` | Absolute repository root containing the installed TypeScript and Vite tools |
| `SOLARAITH_REMOTE_ENABLED` | `false` by default |

The local schema configuration uses Hibernate `update` by default. To run the backend, start at the repository root:

```sh
export SOLARAITH_WEBSITE_TOOLING_ROOT="$PWD"
# Enable only on a database with the reviewed Studio migration.
export SOLARAITH_STUDIO_ORCHESTRATION_ENABLED=true
export SOLARAITH_REMOTE_ENABLED=false
# With Google Chrome installed, require browser checks before publication.
export SOLARAITH_BROWSER_TESTS=true
cd backend
mvn spring-boot:run
```

Open the dashboard at `http://localhost:5173`. The local API defaults to `http://localhost:8080/api`. The frontend supports `VITE_API_BASE_URL` as a local override.

## Run a separate demonstration alongside existing services

Leave the existing processes on 5173, 8080 and 5432 alone. The commands below assume local PostgreSQL accepts the current macOS account and the role can create a database. Provision a database once, or use an existing dedicated demo database. Supply DB_PASSWORD privately if required. A generated JWT signing key is suitable for a temporary demo. Changing it invalidates previous sessions on this demo server.

```sh
cd '/Users/rohitsukale/TY SYLLABUS/Solaraith-main'
# On a fresh checkout, install the locked dependencies first with npm ci.
# Run this database creation command only on the first start.
createdb solaraith_demo
export DB_USERNAME="$(id -un)" DB_URL=jdbc:postgresql://127.0.0.1:5432/solaraith_demo
export JWT_SECRET="$(openssl rand -base64 48)" SOLARAITH_WEBSITE_TOOLING_ROOT="$PWD"
export SERVER_ADDRESS=127.0.0.1 PORT=18087 CORS_ALLOWED_ORIGINS=http://127.0.0.1:15173
export SOLARAITH_REMOTE_ENABLED=false SOLARAITH_BROWSER_TESTS=true
(cd backend && mvn spring-boot:run)
```

In another terminal run the following.

```sh
cd '/Users/rohitsukale/TY SYLLABUS/Solaraith-main'
VITE_API_BASE_URL=http://127.0.0.1:18087/api npm run dev -- --host 127.0.0.1 --port 15173 --strictPort
```

For a fresh disposable database, bootstrap the base tables before applying the Studio migration. For an existing installation follow the activation procedure below. Preserve its JWT signing configuration and existing accounts.

## Activate or roll back an existing installation

The normal demonstration uses dashboard 15173, API 18087 and solaraith_demo on PostgreSQL port 5432. Do not run two workers on one queue. Back up first, retain the current deployment and record private configuration outside Git. Run the following migration **only in an approved maintenance window** after quiescing the existing worker. Run as the established database role with credentials supplied privately.

~~~sh
umask 077
BACKUP="$(mktemp -d)/solaraith_demo.dump"
pg_dump -h 127.0.0.1 -p 5432 -Fc -d solaraith_demo -f "$BACKUP"
pg_restore --list "$BACKUP" > "$BACKUP.contents"
psql -X -v ON_ERROR_STOP=1 -h 127.0.0.1 -p 5432 -d solaraith_demo -f backend/migrations/001_studio_foundation.sql
psql -X -h 127.0.0.1 -p 5432 -d solaraith_demo -c "select current_database(), to_regclass('workflow_agent_artifacts');"
~~~

For normal activation, retain the existing datasource username, password and JWT secret. Start the approved replacement backend with these overrides from the repository root. Start the dashboard in a second terminal.

~~~sh
export SOLARAITH_WEBSITE_TOOLING_ROOT="$PWD" SOLARAITH_STUDIO_ORCHESTRATION_ENABLED=true
export SPRING_DATASOURCE_URL=jdbc:postgresql://127.0.0.1:5432/solaraith_demo
export PORT=18087 SERVER_ADDRESS=127.0.0.1 CORS_ALLOWED_ORIGINS=http://127.0.0.1:15173
export SOLARAITH_REMOTE_ENABLED=false SOLARAITH_WEBSITE_DETERMINISTIC_STYLING=true
export OLLAMA_BASE_URL=http://127.0.0.1:11434 OLLAMA_MODEL=llama3.2:latest
unset SOLARAITH_MOCK_INFERENCE
ollama list
(cd backend && mvn spring-boot:run)
~~~

~~~sh
VITE_API_BASE_URL=http://127.0.0.1:18087/api npm run dev -- --host 127.0.0.1 --port 15173 --strictPort
~~~

Verify anonymous requests receive 401, CORS accepts only the intended dashboard origins, authenticated users can reopen historical versions and the new mode appears. For rollback, stop the replacement processes, restore the previous code/configuration and JWT, and check the previous releases. If database recovery is necessary, restore the backup into a new empty recovery database, validate counts and hashes, then switch the datasource with approval. Preserve the active database.

## Build and revise an application

Open /register or /login, then /dashboard/new. Choose **AI Agent Development** for AI-written source or **Rule-Based Studio** for offline generation and enter one product description. The project name is optional. For example, try “Build a clothing shop with categories, price filters, cart and checkout.” After publication, add “Change the theme to dark blue”, “Add a wishlist page” and “Improve the mobile layout with a mobile navigation menu”. Select a historical version to inspect, preview, copy or download it. Restore creates another version. New changes always target the active version.

For a custom rule-based workflow, try “Track exhibits with artist, title, gallery and quantity. Statuses: proposed, accepted and displayed.” This creates a searchable record editor with custom status transitions and quantity totals. Use a separate sentence for each collection. The local English parser combines common capabilities with user-defined fields. It uses fictional products, books, events, profile content and time slots. Review the listed features and assumptions before relying on a demo. Supply product requirements only. Operator checklists, backend activation instructions and credential material can be rejected.

### Rule-Based Studio execution and shared storage

- The React dashboard posts a project with the studio flag, then submits a request to /api/projects/{project}/builds. Access requires the owner's JWT. History, cancel, source, preview and ZIP endpoints are scoped to that project and build ID. Legacy project rows and original artifact records remain separate.
- PostgreSQL stores attempts in application_builds. Hibernate update adds this table and a nullable studio column to projects. Use a backup and reviewed migration for managed databases. The queue checks the expected parent under a project lock. An optimistic revision prevents cancellation and publication from silently overwriting each other. The most recent numbered, completed build is active. An interrupted attempt is marked failed on single-server startup.
- The optional model proposes a JSON delta with add, collections, theme and navigation. The local planner uses the same validated patch format. backend/studio/spec.mjs validates the resulting specification with Zod. It contains identity, purpose, category, roles, routes, capabilities, editable collections, design settings, storage, dependencies, checks and limitations. Only screen data reaches the generated model. The operator prompt and internal workflow reports stay outside the preview and source archive.
- backend/studio/build.mjs combines the previous source map with targeted changes and verifies the full result against the trusted manifest. UI, data service, logic, model, samples, theme, base styling, tests, entry point, configuration and README are exported. All dependencies are pinned to versions installed in the repository. The isolated build uses a temporary directory and a link to preinstalled tools. No package installation or generated shell command runs during a build.
- Each candidate runs strict TypeScript, Vite and Node state assertions. With SOLARAITH_BROWSER_TESTS=true, Playwright also runs the production bundle in Chrome with intercepted requests, checks navigation, exercises supported actions and checks mobile overflow. Missing Chrome fails that gate. Browser tests are opt-in by default. Java reads the compiled assets, creates a ZIP, checks every entry byte-for-byte, then saves all delivery artifacts together. Source and preview are fetched only for published versions.
- AI Agent Development requires SOLARAITH_STUDIO_ORCHESTRATION_ENABLED=true and the reviewed Studio migration. Explicit offline Rule-Based Studio skips inference even when orchestration is enabled. API clients that omit the mode retain their earlier behavior.
- The preview runs JavaScript inside an opaque sandbox with a restrictive content security policy. The parent accepts only bounded storage snapshots from its own frame. Versions within a project share compatible demo data, including historical previews. Restoring source does not rewind browser records. Standalone apps use project-specific localStorage keys. Use only fictional data. The demo provides no production login, payment, email, secure database or external integrations.
- The server clears the child environment, restricts executable paths, limits Node heap and applies build deadlines. This is intended for a trusted, single-server developer environment. It does not offer container-grade isolation, host-wide CPU limits, or a network firewall. Use separate worker containers, service authentication and audited migrations for production. Replace src/storage.ts and connect business actions to server-side validation before handling real data.

### Planner settings and troubleshooting

Explicit offline rules make zero inference requests. The optional planner influences the specification and source stays deterministic. With orchestration enabled the optional planning path also runs engineering agents. Remote-enabled AI builds are prepared with eight waiting tasks until the authenticated owner authorizes the exact project/workflow pair. Credentials belong only in the backend environment.

| Setting | Default and behavior |
|---|---|
| SOLARAITH_INITIAL_REQUESTS, SOLARAITH_CHANGE_REQUESTS | 1 each, bounded to 0–4 AI planning attempts per submission |
| SOLARAITH_REPAIRS | 0, bounded to 0–3 extra attempts for malformed specifications within the total allowance |
| SOLARAITH_BROWSER_TESTS | false, set true to require installed Chrome |
| SOLARAITH_STUDIO_ORCHESTRATION_ENABLED | false; requires the reviewed Phase 2A migration and explicit operator approval |
| SOLARAITH_WEBSITE_TOOLING_ROOT | Absolute checkout root containing backend/studio and node_modules |
| APP_GENERATION_CAPABILITIES_WEBSITE_PROVIDER | ollama or separately enabled openai-compatible with the Gemini free-tier safeguards |
| APP_GENERATION_CAPABILITIES_WEBSITE_MODEL | Provider-approved model name. The legacy Gemini adapter restricts this to its existing approved model |
| APP_GENERATION_CAPABILITIES_WEBSITE_TIMEOUT | 90s by default for artifact requests |

Planning attempts count dispatch attempts, including failures. Zero reported tokens may indicate missing provider usage data. Quota or provider errors stop the submission. Fix the server configuration before retrying. No automatic paid fallback is used. Check the installed versions with npm ls --depth=0 if tooling fails. Node must be on the worker PATH (/opt/homebrew/bin, /usr/local/bin, /usr/bin or /bin). If the API is unreachable, verify VITE_API_BASE_URL, CORS_ALLOWED_ORIGINS, the PostgreSQL connection and JWT_SECRET. If a stale parent is rejected, reload the project. If a failed build is listed, inspect its stage diagnostic, reuse the request and correct it.

Rule-Based Studio supports additive modules, collections, themes and navigation. It does not compile arbitrary model-generated code or install model-selected dependencies. A request outside its vocabulary may be reduced to generic record management or rejected. Re-creating a schema under the same collection name is blocked. Incompatible versions of the trusted templates or installed toolchain can also block rebuilding an old snapshot. Historical downloads and previews remain available. Existing eight-agent projects can be reopened and a new versioned project started separately. Automatic conversion of earlier arbitrary React projects is not implemented.

### Reproduce the local validation

Run npm ci once from the repository root. Keep the original database separate from the test database. The integration fixtures create temporary test users and projects. Provide an empty, private PostgreSQL test database on localhost port 55473 named studio_test with the role studio_test, or adapt the backend connection to your isolated instance. Use a private temporary directory for results. Its session.json contains a short-lived test token and must never be shared.

```sh
npm run build
npm run lint -- --ignore-pattern node_modules --ignore-pattern dist
node --test backend/benchmarks/studio-spec.test.mjs
ROOT="$PWD"
(cd backend && mvn test -Dsolaraith.test.website-tooling="$ROOT")
# In a separate terminal, from the checkout root
export SOLARAITH_WEBSITE_TOOLING_ROOT="$PWD" SOLARAITH_BROWSER_TESTS=true
export SOLARAITH_REMOTE_ENABLED=false PORT=18087 SERVER_ADDRESS=127.0.0.1
export DB_URL=jdbc:postgresql://127.0.0.1:55473/studio_test DB_USERNAME=studio_test
export JWT_SECRET="$(openssl rand -base64 48)" CORS_ALLOWED_ORIGINS=http://127.0.0.1:15173
(cd backend && mvn spring-boot:run)
# In another terminal
VITE_API_BASE_URL=http://127.0.0.1:18087/api npm run dev -- --host 127.0.0.1 --port 15173 --strictPort
# In a third terminal, with Chrome installed
OUT="$(mktemp -d)"
node backend/benchmarks/studio-api.mjs "$OUT"
node backend/benchmarks/studio-browser.mjs "$OUT"
(cd "$OUT/ShopFlow-4" && npm install --ignore-scripts && npm test && npm run build)
node backend/benchmarks/studio-regression.mjs "$OUT"
```

## Legacy eight-stage website workflows

1. In **New Project**, enter the requirements and select **Website**. Click **Create Website Workflow** and confirm that it is **Pending**.
2. Configure the desired generation route. For a remote run, copy the exact **Workflow approval scope** shown in **Generated deliverables** and review the requirements that will be sent.
3. Start the workflow. After it completes, use **Preview Website**, **View Source Code**, or **Download ZIP** under **Generated deliverables**.

Website mode validates and saves App.tsx separately from the stylesheet. A retry checks the saved dependencies and resumes from the earliest invalid or missing checkpoint. Setting `SOLARAITH_WEBSITE_DETERMINISTIC_STYLING=true` enables local generation of missing or invalid CSS from the validated app structure and classes. A valid App.tsx can be reused with remote inference disabled. The dashboard sandbox blocks credential and privileged API access and scopes demo storage to the preview.

## Ollama and optional Gemini

The backend supports capability-specific settings using `APP_GENERATION_CAPABILITIES_<CAPABILITY>_PROVIDER`, with corresponding model, context, output, and timeout options. Ollama is the default. Remote generation requires explicit enablement, a provider configuration, and exact project/workflow authorization. Versioned builds receive owner consent after preparation. Legacy runs use the exact-scope allowlist. Credentials such as `GEMINI_API_KEY` must be supplied through the environment.

The controlled Gemini route uses the billing-disabled free-tier project, `gemini-3.5-flash-lite`, zero cost settings, and a bounded request and token budget. Quota or billing errors stop generation. Transient HTTP 503 responses defer the next eligible dispatch. The active provider does not fall back to another provider. See the [benchmark and activation runbook](backend/benchmarks/README.md) for configuration, quota confirmation, and local-only checkpoint recovery.

## Verification status

The isolated backend suite passed 221 tests including seven PostgreSQL checks, with no skips. All six Node checks passed. The dashboard production build passed. Lint reported 15 existing empty-file warnings. Isolated Chrome verification exercised ReadFlow creation, exact-scope consent, all eight task records, version changes, exact restore, failure protection and preview persistence. The mock provider supplied requirements, architecture, source and review. Nine typed artifacts, 18 dependency links and the source, archive and preview hashes matched. The extracted ZIP passed an independent typecheck and build. These checks used a mock provider.

In the first live ReadFlow run, the owner authorized a prepared AI Agent Development workflow. Ollama completed Requirements and returned an Architecture response that failed structured validation. The two calls reported 1,561 tokens in total. The terminal workflow contained one verified requirements artifact and zero published files. Gemini usage was zero. Live source, preview and ZIP verification are pending. The subsequent working-tree change sets field length limits in the provider schema and reports the failed validation rule. Seven focused offline cases passed.

For a single-dispatch source trial set SOLARAITH_WEBSITE_MAX_ATTEMPTS=1, cap the remote request and token budgets, and enable deterministic styling. The default remains two attempts for existing workflows. A focused run of 23 website and provider tests passed after adding the one-attempt setting. Billing-disabled confirmation, current project quota, a backend-only credential and an exact workflow approval are required.

## Regression tests and previous milestone

```sh
# From the repository root
npm run build
npm run lint -- --ignore-pattern node_modules --ignore-pattern dist

# Run in a separate checkout when the local backend is running.
cd backend
mvn test
```

Set `-Dsolaraith.test.website-tooling=/absolute/path/to/repository` for compiler and bundle integration tests. Provider regressions use mocked transports. Benchmarks that contact a model require explicit opt-in.

EventFlow completed all eight stages and was verified through the Solaraith dashboard. Gemini produced the validated App.tsx. Checkpoint recovery preserved it, and deterministic styling completed the build and preview without additional Gemini calls. The browser checks exercised responsive layouts, filtering, event details, registration, duplicate prevention, cancellation, and persistence. The downloadable source archive was checked byte-for-byte against the persisted source and reports.

This milestone covers local frontend-first generation and preview. EventFlow uses browser-local demo data. Generated server integration, production authentication, database migrations, full-stack live readiness, and public deployment still require separate verification. Further validation should cover another website domain and preview retrieval after a separately authorized restart.
