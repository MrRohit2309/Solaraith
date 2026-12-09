package com.solaraith.backend.service;

import com.solaraith.backend.entity.TaskStage;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/** Private version-one handoffs. These records are never part of a delivery DTO. */
final class AgentArtifact {
    private AgentArtifact() {}
    static final int VERSION = 1;
    enum Method { DETERMINISTIC, AI_ASSISTED, RESTORED }
    enum Validation { PASSED, FAILED, DEFERRED }
    // Store diagnostic codes only. Provider exceptions, logs and prompts are not diagnostics.
    enum Diagnostic { INVALID_INPUT, INVALID_OUTPUT, CHECK_FAILED, BROWSER_ONLY, DEPLOYMENT_DEFERRED }
    enum BrowserCheck { PASSED, FAILED, DISABLED }
    enum Type {
        REQUIREMENTS("requirements.json", TaskStage.REQUIREMENT, Requirements.class),
        SPEC("application-spec.json", TaskStage.ARCHITECTURE, Specification.class, REQUIREMENTS),
        PLAN("execution-plan.json", TaskStage.ARCHITECTURE, Plan.class, SPEC),
        SOURCE("source-manifest.json", TaskStage.FRONTEND, Source.class, SPEC, PLAN),
        BACKEND("backend-report.json", TaskStage.BACKEND, Backend.class, PLAN, SOURCE),
        DATABASE("database-report.json", TaskStage.DATABASE, Database.class, PLAN, BACKEND),
        TESTS("test-report.json", TaskStage.TESTING, Tests.class, SOURCE, BACKEND, DATABASE),
        REVIEW("review-report.json", TaskStage.CODE_REVIEW, Review.class, REQUIREMENTS, SPEC, SOURCE, TESTS),
        DELIVERY("delivery-manifest.json", TaskStage.DEVOPS, Delivery.class, SOURCE, TESTS, REVIEW);

        final String file;
        final TaskStage producer;
        final Class<? extends Output> payload;
        final Set<Type> requires;
        Type(String file, TaskStage producer, Class<? extends Output> payload, Type... inputs) {
            this.file = file;
            this.producer = producer;
            this.payload = payload;
            this.requires = Set.of(inputs);
        }
    }

    sealed interface Output permits Requirements, Specification, Plan, Source, Backend, Database, Tests, Review, Delivery {}
    record Requirements(List<String> criteria, List<String> unsupported) implements Output {
        Requirements { criteria = labels(criteria, true); unsupported = labels(unsupported, false); }
    }
    record Specification(List<String> modules, List<String> routes, String specificationHash) implements Output {
        Specification { modules = labels(modules, false); routes = labels(routes, true); hash(specificationHash); }
    }
    record Plan(List<TaskStage> required, List<TaskStage> deferred) implements Output {
        Plan {
            required = List.copyOf(required);
            deferred = List.copyOf(deferred);
            var stages = EnumSet.noneOf(TaskStage.class);
            stages.addAll(required);
            stages.addAll(deferred);
            check(stages.size() == TaskStage.values().length && stages.size() == required.size() + deferred.size());
            check(Set.of(TaskStage.BACKEND, TaskStage.DATABASE).containsAll(deferred));
        }
    }
    record Source(Map<String,String> fileHashes) implements Output {
        Source {
            fileHashes = Map.copyOf(fileHashes);
            check(!fileHashes.isEmpty());
            fileHashes.forEach((path, digest) -> {
                check(path.matches("(?:src/)?[A-Za-z0-9_-]+[.][a-z0-9]+"));
                hash(digest);
            });
        }
    }
    record Backend(boolean deferred, List<String> endpoints) implements Output {
        Backend { endpoints = labels(endpoints, !deferred); check(!deferred || endpoints.isEmpty()); }
    }
    record Database(boolean deferred, String storage) implements Output {
        Database { label(storage); }
    }
    record Tests(boolean typecheck, boolean bundle, boolean regression, BrowserCheck browser) implements Output {
        Tests { Objects.requireNonNull(browser); }
    }
    record Review(List<String> checkedCriteria, List<String> gaps, String reportSha256) implements Output {
        Review {
            checkedCriteria = labels(checkedCriteria, true);
            gaps = labels(gaps, false);
            hash(reportSha256);
        }
    }
    record Delivery(String archiveHash, String previewHash, boolean deploymentDeferred) implements Output {
        Delivery { hash(archiveHash); hash(previewHash); check(deploymentDeferred); }
    }
    record Usage(String provider, String model, int attempts, Integer inputTokens, Integer outputTokens) {
        Usage {
            check(Set.of("ollama", "openai-compatible").contains(provider));
            check(model != null && model.matches("[A-Za-z0-9][A-Za-z0-9_.:/@-]{0,127}"));
            check(attempts > 0 && (inputTokens == null || inputTokens >= 0) && (outputTokens == null || outputTokens >= 0));
        }
    }
    record Ref(UUID id, Type type, String sha256) {
        Ref { Objects.requireNonNull(id); Objects.requireNonNull(type); hash(sha256); }
    }
    record Entry(Type type, List<Ref> inputs, Output output, Method method, Validation validation,
                 Instant started, Instant finished, Diagnostic diagnostic, Usage usage) {
        Entry {
            inputs = List.copyOf(inputs);
            check(type.payload.isInstance(output) && method != null && validation != null && !finished.isBefore(started));
            check(inputs.size() == type.requires.size() &&
                    type.requires.equals(new HashSet<>(inputs.stream().map(Ref::type).toList())));
            check((method == Method.AI_ASSISTED) == (usage != null));
            boolean deferred = output instanceof Backend b && b.deferred() || output instanceof Database d && d.deferred();
            check(deferred == (validation == Validation.DEFERRED));
            if (deferred) check(diagnostic == Diagnostic.BROWSER_ONLY);
            if (validation == Validation.FAILED)
                check(diagnostic == Diagnostic.INVALID_INPUT || diagnostic == Diagnostic.INVALID_OUTPUT || diagnostic == Diagnostic.CHECK_FAILED);
            if (validation == Validation.PASSED) {
                check(diagnostic == null || type == Type.DELIVERY && diagnostic == Diagnostic.DEPLOYMENT_DEFERRED);
                if (output instanceof Tests t) check(t.typecheck && t.bundle && t.regression && t.browser != BrowserCheck.FAILED);
            }
        }
    }

    private static final Pattern SHA = Pattern.compile("[0-9a-f]{64}");
    private static void hash(String value) { check(value != null && SHA.matcher(value).matches()); }
    private static void label(String value) { check(value != null && !value.isBlank() && value.length() <= 512); }
    private static List<String> labels(List<String> values, boolean required) {
        var copy = List.copyOf(values);
        check(!required || !copy.isEmpty());
        copy.forEach(AgentArtifact::label);
        return copy;
    }
    static void check(boolean valid) {
        if (!valid) throw new IllegalArgumentException("Invalid agent artifact contract or dependency.");
    }
}
