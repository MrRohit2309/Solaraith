package com.solaraith.backend.service;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.sql.Timestamp;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

@Component
class RemoteGenerationLimits {
    private static final String ROOT = "app.generation.remote.";
    private static final int MAX_TRACKED_WORKFLOWS = 1024;
    private static final BigDecimal MILLION = BigDecimal.valueOf(1_000_000);
    private static final Pattern INFERENCE_TOKENS = Pattern.compile("context=(\\d+),\\s*maxOutput=(\\d+)");
    // Contract units create child virtual threads. They inherit the same execution and budget.
    private final InheritableThreadLocal<Execution> current = new InheritableThreadLocal<>();
    private final Map<Scope, Usage> reservations = new HashMap<>();
    private static final long GEMINI_PACING_NANOS = TimeUnit.SECONDS.toNanos(5);
    private static final long UNAVAILABLE_BACKOFF_NANOS = TimeUnit.SECONDS.toNanos(10);
    private final Environment environment;
    private final LongSupplier nowNanos;
    private final Sleeper sleeper;
    private final JdbcTemplate db;
    private final Set<Scope> explicitlyApproved = ConcurrentHashMap.newKeySet();
    private final Set<Scope> revoked = ConcurrentHashMap.newKeySet();
    private final Set<Scope> blockedScopes = ConcurrentHashMap.newKeySet();
    private final Map<Scope,Integer> unavailableFailures = new HashMap<>();

    @FunctionalInterface
    interface Sleeper {
        void sleep(long nanos) throws InterruptedException;
    }

    record PersistedLedger(Usage usage, int unavailableFailures, boolean blocked) {}

    private int geminiRequests;
    private long lastGeminiDispatch;
    private boolean geminiStopped;

    @Autowired
    RemoteGenerationLimits(Environment environment, JdbcTemplate db) {
        this(environment, System::nanoTime, TimeUnit.NANOSECONDS::sleep, db);
    }

    RemoteGenerationLimits(Environment environment) {
        this(environment, System::nanoTime, TimeUnit.NANOSECONDS::sleep, null);
    }

    RemoteGenerationLimits(Environment environment, LongSupplier nowNanos, Sleeper sleeper) {
        this(environment, nowNanos, sleeper, null);
    }

    RemoteGenerationLimits(Environment environment, LongSupplier nowNanos, Sleeper sleeper, JdbcTemplate db) {
        this.environment = environment;
        this.nowNanos = nowNanos;
        this.sleeper = sleeper;
        this.db = db;
    }

    void withinWorkflow(UUID projectId, UUID workflowId, Runnable work) {
        withinWorkflow(projectId, workflowId, GenerationPolicy.ADVANCED, work);
    }

    void withinWorkflow(UUID projectId, UUID workflowId, GenerationPolicy policy, Runnable work) {
        // A helper (including an inherited provider thread) must not replace a
        // restricted worker with the legacy default or a different consent scope.
        var parent = current.get();
        if (parent != null && parent.policy != GenerationPolicy.ADVANCED) {
            throw rejection("CONFIGURATION", "Cannot nest workflows inside native or hybrid generation.");
        }
        // All three dispatchers enter here, including local and Rules executions.
        try (var fence = ProjectExecutionFence.enter(db, projectId)) {
            // A cancelled job can remain in the executor until after deletion commits.
            if (db != null && !Boolean.TRUE.equals(db.queryForObject(
                    "select exists(select from projects where id=?)", Boolean.class, projectId))) return;
            runScoped(new Execution(new Scope(projectId, workflowId), fence, policy), work);
        }
    }

    ProjectExecutionFence retainProviderFence() {
        authorize();
        return current.get().fence.retain();
    }

    private void runScoped(Execution execution, Runnable work) {
        var previous = current.get();
        var scope = execution.scope;
        current.set(execution);
        try {
            work.run();
        } finally {
            execution.active = false;
            if (previous == null || !previous.scope.equals(scope)) {
                explicitlyApproved.remove(scope);
                revoked.remove(scope);
            }
            if (previous == null) current.remove();
            else current.set(previous);
        }
    }

    boolean enabled() {
        return environment.getProperty(ROOT + "enabled", Boolean.class, false);
    }

    synchronized void approveWorkflow(UUID projectId, UUID workflowId) {
        if (!enabled()) throw rejection("DISABLED", "Remote generation is disabled.");
        var scope = new Scope(projectId, workflowId);
        if (revoked.contains(scope)) {
            throw rejection("CONSENT_REQUIRED", "This project workflow has been cancelled.");
        }
        if (explicitlyApproved.size() >= MAX_TRACKED_WORKFLOWS && !explicitlyApproved.contains(scope)) {
            throw rejection("BUDGET", "Remote workflow authorization tracker is at capacity.");
        }
        explicitlyApproved.add(scope);
    }

    synchronized void approveRecovery(UUID projectId, UUID workflowId) {
        approveWorkflow(projectId, workflowId);
        var scope = new Scope(projectId, workflowId);
        var usage = hydrate(scope);
        if (usage != null) {
            // Preserve the cumulative request/token/cost ledger and backoff state while granting fresh per-file retries.
            var recovered = new Usage(usage.requests(), usage.tokens(), usage.cost(),
                    usage.unavailableSince(), 0, 0);
            reservations.put(scope, recovered);
            persist(scope, recovered, unavailableFailures.getOrDefault(scope, 0), blockedScopes.contains(scope));
        }
    }

    synchronized void revokeWorkflow(UUID projectId, UUID workflowId) {
        var scope = new Scope(projectId, workflowId);
        if (explicitlyApproved.remove(scope)) revoked.add(scope);
    }

    synchronized void clearWorkflowAuthorization(UUID projectId, UUID workflowId) {
        var scope = new Scope(projectId, workflowId);
        explicitlyApproved.remove(scope);
        revoked.remove(scope);
    }

    void authorize() {
        Execution execution = current.get();
        if (execution != null && execution.policy == GenerationPolicy.NATIVE) {
            throw rejection("DISABLED", "Native generation cannot use a remote provider. Select local Ollama or disable AI-assisted planning.");
        }
        if (!enabled()) {
            throw rejection("DISABLED", "Remote generation is disabled.");
        }
        if (execution == null || !execution.active || revoked.contains(execution.scope) || !approved(execution)) {
            throw rejection("CONSENT_REQUIRED", "External generation requires explicit approval for this project and workflow.");
        }
    }

    private boolean approved(Execution execution) {
        if (explicitlyApproved.contains(execution.scope)) return true;
        if (execution.policy != GenerationPolicy.ADVANCED) return false;
        String allowed = environment.getProperty(ROOT + "allowed-workflows", "");
        return java.util.Arrays.stream(allowed.split(",")).map(String::strip).anyMatch(execution.scope.permission()::equals);
    }

    void checkDispatch(AiService.Inference inference, String path) {
        var execution = current.get();
        if (execution == null || execution.policy == GenerationPolicy.ADVANCED) return;
        if (!execution.active) throw rejection("CANCELLED", "Generation has ended.");
        boolean local = "ollama".equals(inference.provider());
        if (!local || execution.policy == GenerationPolicy.HYBRID) authorize();
        if (local) execution.policy.checkLocal(environment, inference, path);
    }

    boolean geminiFreeTier() {
        return environment.getProperty(ROOT + "gemini-free-tier", Boolean.class, false);
    }

    synchronized void reserve(GenerationProvider.Request request) throws InterruptedException {
        authorize();
        int context = request.inference().context();
        int output = request.inference().maxOutput();
        boolean website = request.capability() == GenerationCapability.WEBSITE || request.capability() == GenerationCapability.AIS;
        boolean appUnit = website && FrontendWebsite.APP.equals(request.artifactPath());
        boolean styleUnit = website && FrontendWebsite.STYLE.equals(request.artifactPath());
        Scope scope = current.get().scope;
        int maxRequests = positiveInt("max-requests");
        long maxTokens = positiveInt("max-tokens");
        long reservedTokens = (long) context + output;
        boolean free = geminiFreeTier();
        if (free) {
            if (!environment.getProperty("SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED", Boolean.class, false)) {
                throw rejection("CONFIGURATION", "Confirm the Gemini project has billing disabled before dispatch.");
            }
            int daily = positiveInt("gemini-daily-limit");
            int remaining = positiveInt("gemini-daily-remaining");
            if (remaining > daily) throw rejection("CONFIGURATION", "Gemini remaining quota exceeds the confirmed daily limit.");
            if (context > 16_000 || output > 8_192) {
                throw rejection("CONFIGURATION", "Gemini free-tier per-request token limit exceeded.");
            }
            int geminiCap = Math.min(10, remaining);
            if (geminiStopped || geminiRequests >= Math.min(maxRequests, geminiCap)) {
                throw rejection("BUDGET", "The confirmed Gemini free-tier request allowance is exhausted.");
            }
            maxRequests = Math.min(maxRequests, geminiCap);
        }
        BigDecimal maxCost = decimal("max-estimated-cost-usd", !free);
        BigDecimal inputRate = decimal("input-usd-per-million-tokens", false);
        BigDecimal outputRate = decimal("output-usd-per-million-tokens", false);
        if (free && (maxCost.signum() != 0 || inputRate.signum() != 0 || outputRate.signum() != 0)) {
            throw rejection("CONFIGURATION", "The Gemini free-tier profile requires a zero expenditure limit and zero rates.");
        }
        BigDecimal cost = inputRate.multiply(BigDecimal.valueOf(context))
                .add(outputRate.multiply(BigDecimal.valueOf(output))).divide(MILLION);

        Usage usage = hydrate(scope);
        if (blockedScopes.contains(scope)) {
            throw rejection("BUDGET", "This project workflow's remote budget is blocked.");
        }
        if (usage == null && reservations.size() >= MAX_TRACKED_WORKFLOWS) {
            throw rejection("BUDGET", "Remote workflow budget tracker is at capacity.");
        }
        if (usage == null) usage = new Usage(0, 0, BigDecimal.ZERO, null, 0, 0);
        if ((appUnit && usage.appRequests() >= 2) || (styleUnit && usage.styleRequests() >= 2)) {
            throw rejection("BUDGET", "This website file has used its two authorized generation requests.");
        }
        BigDecimal totalCost = usage.cost().add(cost);
        if (usage.requests() >= maxRequests || reservedTokens > maxTokens - usage.tokens()
                || totalCost.compareTo(maxCost) > 0) {
            throw rejection("BUDGET", "Remote workflow request, token or estimated cost budget exhausted.");
        }
        long now = nowNanos.getAsLong();
        long wait = usage.unavailableSince() == null ? 0
                : Math.min(TimeUnit.SECONDS.toNanos(60),
                    UNAVAILABLE_BACKOFF_NANOS * (1L << Math.min(3,Math.max(0,unavailableFailures.getOrDefault(scope,1)-1))))
                    - (now - usage.unavailableSince());
        if (free && geminiRequests > 0) {
            wait = Math.max(wait, GEMINI_PACING_NANOS - (now - lastGeminiDispatch));
        }
        if (wait > 0) {
            sleeper.sleep(wait);
            authorize();
        }
        var reserved = new Usage(usage.requests() + 1, usage.tokens() + reservedTokens, totalCost, null,
                usage.appRequests() + (appUnit ? 1 : 0), usage.styleRequests() + (styleUnit ? 1 : 0));
        persist(scope, reserved, unavailableFailures.getOrDefault(scope, 0), false);
        reservations.put(scope, reserved);
        if (free) {
            ++geminiRequests;
            lastGeminiDispatch = nowNanos.getAsLong();
        }
    }

    synchronized void deferAfterServiceUnavailable() {
        Scope scope = current.get().scope;
        int failures = unavailableFailures.merge(scope, 1, Integer::sum);
        var usage = hydrate(scope);
        if (usage == null) throw rejection("LEDGER", "Remote usage reservation is missing.");
        var deferred = new Usage(usage.requests(), usage.tokens(), usage.cost(), nowNanos.getAsLong(),
                usage.appRequests(), usage.styleRequests());
        persist(scope, deferred, failures, blockedScopes.contains(scope));
        reservations.put(scope, deferred);
    }

    synchronized int geminiRequestCount() {
        return geminiRequests;
    }

    synchronized void block() {
        Scope scope = current.get().scope;
        if (geminiFreeTier()) geminiStopped = true;
        blockedScopes.add(scope);
        var usage = hydrate(scope);
        if (usage != null) persist(scope, usage, unavailableFailures.getOrDefault(scope, 0), true);
    }

    private int positiveInt(String key) {
        try {
            int value = Integer.parseInt(environment.getProperty(ROOT + key, ""));
            if (value > 0) return value;
        } catch (NumberFormatException ignored) {
            // Configuration values are deliberately omitted from diagnostics.
        }
        throw rejection("CONFIGURATION", "A positive remote " + key + " is required.");
    }

    private BigDecimal decimal(String key, boolean positive) {
        try {
            BigDecimal value = new BigDecimal(environment.getProperty(ROOT + key, ""));
            if (value.signum() > 0 || (!positive && value.signum() == 0)) return value;
        } catch (NumberFormatException ignored) {
            // Rates must be configured from the approved provider's actual pricing.
        }
        throw rejection("CONFIGURATION", "A valid remote " + key + " is required.");
    }

    static AiService.GenerationFailure rejection(String category, String reason) {
        return new AiService.GenerationFailure(OpenAiCompatibleGenerationProvider.ID, category, reason);
    }

    private Usage hydrate(Scope scope) {
        Usage existing = reservations.get(scope);
        if (existing != null || db == null) return existing;
        PersistedLedger persisted = readPersisted(scope);
        if (persisted == null || (persisted.usage().requests() == 0 && !persisted.blocked())) return null;
        if (reservations.size() >= MAX_TRACKED_WORKFLOWS) {
            throw rejection("BUDGET", "Remote workflow budget tracker is at capacity.");
        }
        reservations.put(scope, persisted.usage());
        persist(scope, persisted.usage(), persisted.unavailableFailures(), persisted.blocked());
        if (persisted.unavailableFailures() > 0) {
            unavailableFailures.put(scope, persisted.unavailableFailures());
        }
        if (persisted.blocked()) {
            blockedScopes.add(scope);
        }
        return reservations.get(scope);
    }

    private PersistedLedger readPersisted(Scope scope) {
        try {
            var rows = db.query("""
                    SELECT request_count, reserved_tokens, estimated_cost, app_requests, style_requests,
                           unavailable_failures, unavailable_since, blocked
                    FROM remote_generation_ledger WHERE project_id=? AND workflow_id=?
                    """, (rs, n) -> {
                Timestamp unavailableAt = rs.getTimestamp("unavailable_since");
                Long since = unavailableAt == null ? null : monotonicSince(unavailableAt.toInstant());
                return new PersistedLedger(new Usage(rs.getInt("request_count"), rs.getLong("reserved_tokens"),
                        rs.getBigDecimal("estimated_cost"), since, rs.getInt("app_requests"),
                        rs.getInt("style_requests")), rs.getInt("unavailable_failures"),
                        rs.getBoolean("blocked"));
            }, scope.project(), scope.workflow());
            if (!rows.isEmpty()) return rows.getFirst();
            return readLegacyLedger(scope);
        } catch (org.springframework.dao.DataAccessException failure) {
            throw rejection("LEDGER", "Remote usage ledger is unavailable; no remote request was sent.");
        }
    }

    // Called inside the deletion transaction before logs and generated files disappear.
    // Use the same historical evidence as restart hydration without changing runtime budgets.
    void archiveLegacyUsage(UUID project, UUID workflow) {
        var ledger = readLegacyLedger(new Scope(project, workflow));
        if (ledger == null) return;
        var usage = ledger.usage();
        db.update("""
                insert into remote_generation_archive
                    (project_id,workflow_id,request_count,reserved_tokens,estimated_cost,app_requests,
                     style_requests,unavailable_failures,unavailable_since,blocked,updated_at,reconstructed)
                values (?,?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP,true)
                """, project, workflow, usage.requests(), usage.tokens(), usage.cost(), usage.appRequests(),
                usage.styleRequests(), ledger.unavailableFailures(), unavailableAt(usage), ledger.blocked());
    }

    private PersistedLedger readLegacyLedger(Scope scope) {
        Set<String> preDispatch = Set.of("DISABLED", "CONSENT_REQUIRED", "CREDENTIALS", "CONFIGURATION", "BUDGET", "CONTEXT");
        var logs = db.query("""
                SELECT l.artifact_path, l.failure_category, l.model_name, l.prompt_tokens,
                       l.completion_tokens, l.timestamp, l.message
                FROM agent_logs l
                JOIN workflow_tasks t ON t.id = l.workflow_task_id
                JOIN workflow_runs w ON w.id = t.workflow_run_id
                WHERE w.project_id = ? AND w.id = ? AND l.generation_source = 'AI' AND l.failure_category IS NOT NULL
                ORDER BY l.timestamp ASC
                """, (rs, n) -> Map.of(
                "path", String.valueOf(rs.getString("artifact_path")),
                "category", String.valueOf(rs.getString("failure_category")),
                "model", String.valueOf(rs.getString("model_name")),
                "promptTokens", rs.getObject("prompt_tokens") == null ? -1 : rs.getInt("prompt_tokens"),
                "completionTokens", rs.getObject("completion_tokens") == null ? -1 : rs.getInt("completion_tokens"),
                "timestamp", rs.getTimestamp("timestamp").toLocalDateTime(),
                "message", String.valueOf(rs.getString("message"))), scope.project(), scope.workflow());

        int requests = 0;
        long tokens = 0;
        int appRequests = 0;
        int styleRequests = 0;
        int failures503 = 0;
        Long unavailableSince = null;
        boolean blocked = false;
        LocalDateTime nowWall = LocalDateTime.now();

        for (var row : logs) {
            String category = (String) row.get("category");
            String message = (String) row.get("message");
            String model = (String) row.get("model");
            boolean remote = message.contains("provider=" + OpenAiCompatibleGenerationProvider.ID)
                    || OpenAiCompatibleGenerationProvider.GEMINI_MODEL.equals(model);
            if (!remote || preDispatch.contains(category)) continue;

            requests++;
            Matcher matcher = INFERENCE_TOKENS.matcher(message);
            if (matcher.find()) {
                tokens += Long.parseLong(matcher.group(1)) + Long.parseLong(matcher.group(2));
            } else {
                int pt = (Integer) row.get("promptTokens");
                int ct = (Integer) row.get("completionTokens");
                if (pt > 0) tokens += pt;
                if (ct > 0) tokens += ct;
            }
            String path = (String) row.get("path");
            if (FrontendWebsite.APP.equals(path)) appRequests++;
            if (FrontendWebsite.STYLE.equals(path)) styleRequests++;
            if ("TRANSIENT_HTTP_503".equals(category)) {
                failures503++;
                long ageNanos = Math.max(0L, Duration.between((LocalDateTime) row.get("timestamp"), nowWall).toNanos());
                unavailableSince = nowNanos.getAsLong() - ageNanos;
            }
            if ("QUOTA_OR_BILLING".equals(category)) {
                blocked = true;
            }
        }

        // Include any completed remote website files not already counted via failed agent_logs.
        List<String> aiFiles = db.queryForList("""
                SELECT f.path FROM generated_files f
                JOIN workflow_runs w ON w.id = f.workflow_run_id
                WHERE w.project_id = ? AND w.id = ? AND f.generation_source = 'AI'
                  AND f.path IN (?, ?)
                """, String.class, scope.project(), scope.workflow(), FrontendWebsite.APP, FrontendWebsite.STYLE);
        var remoteArtifacts = db.query("""
                SELECT a.artifact_type, COALESCE((a.ai_usage->>'attempts')::integer, 1) AS requests,
                       COALESCE((a.ai_usage->>'inputTokens')::bigint, 0)
                           + COALESCE((a.ai_usage->>'outputTokens')::bigint, 0) AS tokens
                FROM workflow_agent_artifacts a
                JOIN workflow_runs w ON w.id = a.workflow_run_id
                WHERE w.project_id = ? AND w.id = ? AND a.ai_usage IS NOT NULL AND a.ai_usage->>'provider' = ?
                """, (rs, n) -> Map.of("type",rs.getString("artifact_type"),
                        "requests",rs.getInt("requests"),"tokens",rs.getLong("tokens")),
                scope.project(), scope.workflow(), OpenAiCompatibleGenerationProvider.ID);

        boolean remoteWebsite = OpenAiCompatibleGenerationProvider.ID.equals(
                environment.getProperty("app.generation.capabilities.website.provider"));
        if (!remoteArtifacts.isEmpty() || remoteWebsite) {
            if (remoteArtifacts.isEmpty()) {
                for (String path : aiFiles) {
                    requests++;
                    if (FrontendWebsite.APP.equals(path)) appRequests++;
                    if (FrontendWebsite.STYLE.equals(path)) styleRequests++;
                }
            } else {
                for (var artifact : remoteArtifacts) {
                    requests += (Integer) artifact.get("requests");
                    tokens += (Long) artifact.get("tokens");
                }
            }
        }

        if (requests == 0 && !blocked) return null;
        return new PersistedLedger(new Usage(requests, tokens, BigDecimal.ZERO, unavailableSince, appRequests, styleRequests),
                failures503, blocked);
    }

    private long monotonicSince(Instant unavailableAt) {
        long age = Math.max(0, Duration.between(unavailableAt, Instant.now()).toNanos());
        return nowNanos.getAsLong() - age;
    }

    private Timestamp unavailableAt(Usage usage) {
        if (usage.unavailableSince() == null) return null;
        long age = Math.max(0, nowNanos.getAsLong() - usage.unavailableSince());
        return Timestamp.from(Instant.now().minusNanos(age));
    }

    private void persist(Scope scope, Usage usage, int failures, boolean blocked) {
        if (db == null) return;
        try {
            db.update("""
                    INSERT INTO remote_generation_ledger
                        (project_id,workflow_id,request_count,reserved_tokens,estimated_cost,
                         app_requests,style_requests,unavailable_failures,unavailable_since,blocked,updated_at)
                    VALUES (?,?,?,?,?,?,?,?,?,?,CURRENT_TIMESTAMP)
                    ON CONFLICT (project_id,workflow_id) DO UPDATE SET
                        request_count=EXCLUDED.request_count,
                        reserved_tokens=EXCLUDED.reserved_tokens,
                        estimated_cost=EXCLUDED.estimated_cost,
                        app_requests=EXCLUDED.app_requests,
                        style_requests=EXCLUDED.style_requests,
                        unavailable_failures=EXCLUDED.unavailable_failures,
                        unavailable_since=EXCLUDED.unavailable_since,
                        blocked=EXCLUDED.blocked,
                        updated_at=CURRENT_TIMESTAMP
                    """, scope.project(), scope.workflow(), usage.requests(), usage.tokens(), usage.cost(),
                    usage.appRequests(), usage.styleRequests(), failures, unavailableAt(usage), blocked);
        } catch (org.springframework.dao.DataAccessException failure) {
            throw rejection("LEDGER", "Remote usage could not be persisted; no further remote request was sent.");
        }
    }

    record Scope(UUID project, UUID workflow) {
        String permission() { return project + "/" + workflow; }
    }

    private static final class Execution {
        private final Scope scope;
        private volatile boolean active = true;

        private final ProjectExecutionFence fence;

        private final GenerationPolicy policy;

        private Execution(Scope scope, ProjectExecutionFence fence, GenerationPolicy policy) {
            this.scope = scope;
            this.fence = fence;
            this.policy = java.util.Objects.requireNonNull(policy);
        }
    }

    record Usage(int requests, long tokens, BigDecimal cost, Long unavailableSince, int appRequests, int styleRequests) {}
}
