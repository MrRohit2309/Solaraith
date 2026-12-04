package com.solaraith.backend.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

final class RouteCoverageRecovery {
    private final RequirementsCoverage coverage;
    private final Map<String, ContractGenerationPlan.Endpoint> accepted = new LinkedHashMap<>();
    private String origin;

    RouteCoverageRecovery(RequirementsCoverage coverage) {
        this.coverage = coverage;
    }

    List<String> pending() {
        var satisfied = new HashSet<String>();
        accepted.values().forEach(endpoint -> satisfied.addAll(endpoint.requirementIds()));
        return coverage.ids().stream().filter(id -> !satisfied.contains(id)).toList();
    }

    String retryContext() {
        if (accepted.isEmpty()) return "";
        return "\nPreserve these accepted endpoints; return only missing or corrected endpoints. "
                + "Keep the frontend origin " + origin + ".\n"
                + accepted.values().stream().map(endpoint -> endpoint.identity() + " " + endpoint.requirementIds()).toList();
    }

    ContractGenerationPlan.Inventory accept(ContractGenerationPlan.Inventory candidate) {
        if (origin != null && !origin.equals(candidate.frontendOrigin())) {
            throw new IllegalArgumentException("Retry must preserve the accepted inventory frontend origin.");
        }
        var problems = new ArrayList<String>();
        for (var endpoint : candidate.endpoints()) {
            var errors = coverage.endpointProblems(endpoint);
            if (!errors.isEmpty()) {
                problems.addAll(errors);
                continue;
            }
            var previous = accepted.get(endpoint.identity());
            if (previous != null) {
                var existingDefinition = previous.definition().deepCopy();
                existingDefinition.remove("requirementIds");
                var offeredDefinition = endpoint.definition().deepCopy();
                offeredDefinition.remove("requirementIds");
                if (!existingDefinition.equals(offeredDefinition)) {
                    problems.add(endpoint.key() + " contradicts an accepted endpoint; preserve it.");
                    continue;
                }
                var ids = new java.util.LinkedHashSet<>(previous.requirementIds());
                ids.addAll(endpoint.requirementIds());
                accepted.put(endpoint.identity(), new ContractGenerationPlan.Endpoint(previous.key(),
                        previous.definition(), previous.placeholders(), List.copyOf(ids)));
                continue;
            }
            String operation = endpoint.definition().path("operationId").asText();
            if (!operation.isEmpty() && accepted.values().stream()
                    .anyMatch(saved -> operation.equals(saved.definition().path("operationId").asText()))) {
                problems.add(endpoint.key() + " duplicates an accepted operation ID.");
                continue;
            }
            accepted.put(endpoint.identity(), endpoint);
        }
        if (!accepted.isEmpty()) origin = candidate.frontendOrigin();
        var missing = pending();
        if (!missing.isEmpty()) problems.addFirst("Uncovered mandatory requirements: " + missing + ".");
        if (accepted.values().stream().noneMatch(endpoint -> !endpoint.definition().path("operationId").asText().isBlank())) {
            problems.add("Inventory needs at least one frontend operationId.");
        }
        if (!problems.isEmpty()) {
            var feedback = new StringBuilder();
            for (String problem : problems) {
                if (feedback.length() + problem.length() > 1000) {
                    feedback.append(" Additional coverage issues omitted.");
                    break;
                }
                if (!feedback.isEmpty()) feedback.append(' ');
                feedback.append(problem);
            }
            throw new IllegalArgumentException(feedback.toString());
        }
        var merged = new ArrayList<ContractGenerationPlan.Endpoint>();
        for (var endpoint : accepted.values()) {
            var definition = endpoint.definition().deepCopy();
            var ids = definition.putArray("requirementIds");
            endpoint.requirementIds().forEach(ids::add);
            merged.add(new ContractGenerationPlan.Endpoint("endpoint" + (merged.size() + 1),
                    definition, endpoint.placeholders(), endpoint.requirementIds()));
        }
        return new ContractGenerationPlan.Inventory(origin, List.copyOf(merged));
    }
}
