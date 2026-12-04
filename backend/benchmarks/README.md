# Synthetic provider benchmark

The standalone test-scope runner exercises Library and Telemetry independently for route inventory, read and write metadata, React, Java business logic, PostgreSQL, and multi-file assembly. It uses the production requirements and contract validators, API-client generator, and strict compiler helpers. It never starts Spring Boot, connects to PostgreSQL, runs SQL, or executes generated application code. Compiler and static checks do not establish runtime correctness.

## Network-free preflight

Copy the backend POM and source to an isolated directory before compiling. Obtain the test classpath from Surefire's `java.class.path` XML property after an offline test run. Run the test-scope main class with no arguments.

```sh
java -cp "$isolated_classpath" com.solaraith.backend.service.RemoteProviderBenchmark
```

The dry run prepares schemas and validates the reference inventories. It prints a synthetic project/workflow pair, 14 units, and a maximum of 28 attempts. Dry run does not read a credential or construct a network client.

## Future execution after separate approval

Run the same class with `--execute` and the following explicitly approved settings. Run one model at a time. Start with the identical fixtures, request limits, validation, and independent units before testing any project data. Use a separate benchmark key and provider-side spending limits. ChatGPT subscription access does not provision API access or billing credit.

- Set `SOLARAITH_BENCHMARK_ALLOW_NETWORK=true` and `SOLARAITH_REMOTE_ENABLED=true`.
- Set `SOLARAITH_REMOTE_ALLOWED_WORKFLOWS` to the exact synthetic pair printed by dry run. An application workflow needs its own exact project/workflow approval.
- Set `APP_GENERATION_DEFAULT_PROVIDER=openai-compatible` or select that provider for all benchmark capabilities individually. Keep production selection unchanged.
- Set `SOLARAITH_REMOTE_ENDPOINT` to the approved HTTPS Chat Completions URL, `SOLARAITH_REMOTE_MODEL` to the approved model, and inject `SOLARAITH_OPENAI_COMPATIBLE_API_KEY` from the local secret environment. The adapter never follows redirects.
- Configure `SOLARAITH_REMOTE_MAX_REQUESTS`, `SOLARAITH_REMOTE_MAX_TOKENS`, `SOLARAITH_REMOTE_MAX_ESTIMATED_COST_USD` and both actual rate settings `SOLARAITH_REMOTE_INPUT_USD_PER_MILLION_TOKENS` and `SOLARAITH_REMOTE_OUTPUT_USD_PER_MILLION_TOKENS`. Reservations use the configured context plus output ceiling, including failed dispatches, and stay charged across workflow retries in the same process. They are planning limits and are not provider invoices or durable spending controls. The ledger resets on restart. Provider-side spending limits remain necessary.
- Set the context, output, temperature and timeout through the existing `app.generation.default.*` or per-capability overrides. For a remote model with fixed sampling, use `temperature=omit`. The adapter rejects oversized serialized inputs rather than truncating them.
- Select `SOLARAITH_REMOTE_STRUCTURED_OUTPUT=json-schema` for an endpoint that supports strict JSON Schema. An approved compatible endpoint that supports only JSON-object mode can select `json-object`, where the schema is included in the prompt and local validation still applies. Choose `SOLARAITH_REMOTE_OUTPUT_LIMIT_FIELD=max_tokens` for endpoints requiring it. There is no automatic mode or provider fallback.
- Supply absolute `SOLARAITH_BENCHMARK_NODE_MODULES`, `SOLARAITH_BENCHMARK_TSC`, and `SOLARAITH_BENCHMARK_SQL_VALIDATOR` paths. The SQL validator is `validate_sql.py` in this directory and requires an isolated Python environment with `pglast`. The Java compile uses the existing test classpath and disables annotation processing.

The runner prints provider, model, attempt, token counts reported by the provider, generation duration, termination and compiler/validation diagnostics. Missing provider usage stays missing. It caps each unit at two attempts and leaves production readiness dependent on live end-to-end evidence.

## Focused Gemini website benchmark

Use a Gemini Developer API project on the free tier with billing disabled. Confirm the exact effective requests per day and remaining requests for this project and `gemini-3.5-flash-lite` in Google AI Studio. Run once in the terminal with the existing exported `GEMINI_API_KEY`. Replace both numeric arguments with the confirmed values.

```sh
cd '/absolute/path/to/Solaraith'
SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED=true \
  sh backend/benchmarks/run-gemini-website.sh CONFIRMED_RPD CONFIRMED_REMAINING
```

The script requires existing Maven, Java, Python 3, and repository TypeScript/Vite dependencies. It compiles the backend in a temporary directory using cached dependencies, with the key removed from the Maven environment. It generates one synthetic Event Management site using the production website bundle path. It generates App.tsx and styles.css separately, with up to two requests per file within the confirmed quota. It reserves at most 51,768 tokens across four requests and stops on quota or billing errors. Limits are process-local. Keep other traffic to the same Gemini project idle during the run and run the command only once per approval.

On success the printed output directory includes validated source under `frontend/` and a static bundle under `dist/`. Only the trusted TypeScript and Vite processes run during this check. Application code requires a separate restricted browser preview without host secrets, internet access, or access to other services. Check combined search and filtering, event details, invalid form and confirmation flows, persistence across reloads, cancellation, and mobile layout before calling the website verified.

Existing full-stack workflows keep their existing mode. To launch a frontend-first workflow after separately approved backend activation, choose **Create Website Workflow** in the dashboard. All eight stages remain visible and the generated reports identify deferred backend and database work. The currently failed full-stack workflow stays associated with its existing artifacts.

## Controlled dashboard website activation

Perform these steps only after approval to restart the backend and to run the selected workflow with Gemini. The dashboard supports a pending Website Workflow. The remote allowlist requires its exact project/workflow pair, so create it first with remote generation disabled if the pair is not known yet. Leave the old full-stack workflow alone.

From the existing backend terminal, keep its database and JWT environment and set the trusted tooling root. If the new backend has not been activated, restart it with this local-only configuration. Load the dashboard code with the existing frontend setup.

```sh
export SOLARAITH_WEBSITE_TOOLING_ROOT="$(git rev-parse --show-toplevel)"
export SOLARAITH_REMOTE_ENABLED=false
cd "$SOLARAITH_WEBSITE_TOOLING_ROOT/backend"
mvn spring-boot:run
```

In **New Project**, enter requirements approved for transmission to Gemini, select **Website**, and choose **Create Website Workflow**. The project overview shows the pending workflow's exact approval scope under **Generated deliverables**. Confirm the daily limit and remaining quota in Google AI Studio for the billing-disabled project. Before the configured restart, ensure the already exported key is available in the backend terminal. Do not print the key.

In the same backend terminal, after stopping only the backend, run the following. The commands ask for the approval scope and quota values only. The proposed four-request limit allows one initial generation and one repair per file, subject to confirmed remaining quota and explicit approval for the new budget.

```sh
printf 'Approved project UUID/workflow UUID: '
read -r SOLARAITH_REMOTE_ALLOWED_WORKFLOWS
printf 'Confirmed daily request limit: '
read -r SOLARAITH_GEMINI_DAILY_LIMIT
printf 'Confirmed requests remaining today: '
read -r SOLARAITH_GEMINI_DAILY_REMAINING
export SOLARAITH_REMOTE_ALLOWED_WORKFLOWS SOLARAITH_GEMINI_DAILY_LIMIT SOLARAITH_GEMINI_DAILY_REMAINING
export SOLARAITH_REMOTE_ENABLED=true SOLARAITH_GEMINI_FREE_TIER=true SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED=true
export SOLARAITH_REMOTE_ENDPOINT='https://generativelanguage.googleapis.com/v1beta/openai/chat/completions'
export SOLARAITH_REMOTE_MODEL=gemini-3.5-flash-lite
export SOLARAITH_REMOTE_OUTPUT_LIMIT_FIELD=max_tokens SOLARAITH_REMOTE_STRUCTURED_OUTPUT=json-schema
export SOLARAITH_REMOTE_MAX_REQUESTS=4 SOLARAITH_REMOTE_MAX_TOKENS=51768
export SOLARAITH_REMOTE_MAX_ESTIMATED_COST_USD=0 SOLARAITH_REMOTE_INPUT_USD_PER_MILLION_TOKENS=0 SOLARAITH_REMOTE_OUTPUT_USD_PER_MILLION_TOKENS=0
export APP_GENERATION_CAPABILITIES_WEBSITE_PROVIDER=openai-compatible
export APP_GENERATION_CAPABILITIES_WEBSITE_CONTEXT=8192 APP_GENERATION_CAPABILITIES_WEBSITE_MAX_OUTPUT=6000
export APP_GENERATION_CAPABILITIES_WEBSITE_TIMEOUT=120s
cd "$SOLARAITH_WEBSITE_TOOLING_ROOT/backend"
mvn spring-boot:run
```

Verify startup and authenticated access before clicking **Start Workflow** for the selected pending Website Workflow. When the workflow shows **Completed**, select **Preview Website** in **Generated deliverables**. The same section offers **View Source Code** and a source **Download ZIP**. Opening a previously built preview does not need Gemini or a running Node web server. A workflow completed before preview persistence was introduced must be regenerated through an explicitly authorized new Website Workflow to obtain a dashboard preview.

The quota ledger is process-local. Confirm remaining quota again after restarts or other project API traffic. Preview data is scoped to this browser, project, and workflow, with a 32 KiB snapshot limit. Preview documents use an opaque-origin sandbox and disable connections and form submissions in CSP. Keep the application API authenticated and its CORS configuration restricted to the trusted dashboard origin.

### Offline browser isolation test

```sh
env -u GEMINI_API_KEY node backend/benchmarks/check-website-preview.mjs \
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome'
```

This opens an ephemeral loopback harness and a fresh Chromium profile, renders a synthetic preview, and verifies that the frame cannot read dashboard storage or cookies or send an API request. It also checks that the scoped preview storage shim can read and update a registration.

The browser check also accepts the existing synthetic EventFlow `dist` directory as a second argument after the Chromium executable. That fixture check renders the saved bundle and exercises category filtering and the registration form's empty-name validation. It makes no model requests.

The browser harness creates and deletes a disposable profile with password saving and autofill disabled. On macOS it uses Chromium’s mock Keychain. On Linux it selects the basic password store.

### Recover an existing failed Website Workflow

With separate activation and budget approval, use the same scoped activation commands with the failed Website Workflow’s existing scope. After startup verification and separate execution authorization, choose **Retry Failed Stage** once. Existing valid Requirements, Architecture and source checkpoints are reused. If stylesheet generation fails, the independently validated App.tsx remains available in the saved source. Reconfirm remaining daily quota before any restart because the request ledger is process-local.

### Recover a validated App.tsx with local styling

Enable this opt-in mode only after an authorized backend restart. In the existing backend terminal, run the block below after stopping only the backend. The subshell inherits the database and JWT environment. It removes remote credentials from the restarted process and disables remote dispatch. Keeping the Website provider explicitly set to the existing OpenAI-compatible route makes an unexpected App.tsx regeneration fail closed while remote dispatch is disabled.

```zsh
(
  unsetopt XTRACE VERBOSE
  unset GEMINI_API_KEY SOLARAITH_OPENAI_COMPATIBLE_API_KEY
  unset APP_GENERATION_DEFAULT_PROVIDER SOLARAITH_REMOTE_ALLOWED_WORKFLOWS
  export SOLARAITH_REMOTE_ENABLED=false
  export APP_GENERATION_CAPABILITIES_WEBSITE_PROVIDER=openai-compatible
  export SOLARAITH_WEBSITE_DETERMINISTIC_STYLING=true
  export SOLARAITH_WEBSITE_TOOLING_ROOT="$(git rev-parse --show-toplevel)"
  cd "$SOLARAITH_WEBSITE_TOOLING_ROOT/backend" || exit 1
  mvn spring-boot:run
)
```

Verify the running configuration and the saved App.tsx fingerprint before separately authorizing a single **Retry Failed Stage** on the existing workflow. Local styling applies to missing or invalid CSS checkpoints. It does not replace an already-valid stylesheet solely because the flag changed.

The offline interaction check uses a Vite bundle built from the saved EventFlow sources and the local stylesheet. It exercises the actual app in the production preview document with a disposable Chromium profile, mock Keychain on macOS, and a loopback-only fixture server.

```sh
env -u GEMINI_API_KEY node backend/benchmarks/check-eventflow-local-styling.mjs \
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome' \
  /absolute/path/to/isolated/dist /absolute/path/to/existing/screenshots-directory
```
