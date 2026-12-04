package com.solaraith.backend.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

final class RequirementsCoverage {
    private static final Pattern ENDPOINT = Pattern.compile(
            "(?<![A-Za-z0-9])(" + String.join("|", ApplicationContractFormat.METHODS) + ")\\s+`?(/[A-Za-z0-9._~/{}/-]+)`?");
    private static final Pattern OPERATION = Pattern.compile("(?i)\\boperation(?: ID)?\\s+([A-Za-z_$][A-Za-z0-9_$]*)");
    private static final Pattern QUERY = Pattern.compile(
            "(?i)\\b(?:(string|integer|number|boolean|uuid)\\s+)?query(?: parameter)?\\s+`?([A-Za-z_$][A-Za-z0-9_$]*)");
    private static final Pattern QUERY_SUFFIX = Pattern.compile("^\\?[^\\s`)]+");
    private static final Pattern BEARER = Pattern.compile("(?i)\\bBearer\\b");
    private static final Pattern GLOBAL_BEARER = Pattern.compile("(?i)\\ball (?:routes|endpoints)\\b[^.\\n]*\\bBearer\\b");
    private static final Pattern ROLES = Pattern.compile(
            "\\bAllow ((?:[A-Z][A-Z_0-9]+)(?:(?:,? and |,\\s*)[A-Z][A-Z_0-9]+)*)\\s+(?:JWTs?|roles?)\\b");
    static final Map<String, Object> EXTRACTION_SCHEMA = Map.of("type", "object", "additionalProperties", false,
            "required", List.of("operations"), "properties", Map.of("operations", Map.of("type", "array", "minItems", 1,
                    "items", Map.of("type", "string"))));

    record Requirement(String id, String source, String method, String route, String operation,
            Map<String, String> query, String authentication, Set<String> roles) {
        boolean explicitEndpoint() {
            return !method.isEmpty();
        }
    }

    private final Map<String, Requirement> requirements;

    private RequirementsCoverage(List<Requirement> requirements) {
        var ordered = new LinkedHashMap<String, Requirement>();
        requirements.forEach(requirement -> ordered.putIfAbsent(requirement.id(), requirement));
        this.requirements = java.util.Collections.unmodifiableMap(ordered);
    }

    static RequirementsCoverage explicit(String source, String basePath) {
        var matcher = ENDPOINT.matcher(source);
        var declarations = new ArrayList<int[]>();
        var methods = new ArrayList<String>();
        var paths = new ArrayList<String>();
        boolean globalBearer = GLOBAL_BEARER.matcher(source).find();
        while (matcher.find()) {
            declarations.add(new int[]{matcher.start(), matcher.end()});
            methods.add(matcher.group(1));
            paths.add(matcher.group(2));
        }
        var result = new ArrayList<Requirement>();
        for (int index = 0; index < declarations.size(); index++) {
            int[] positions = declarations.get(index);
            int end = index + 1 < declarations.size() ? declarations.get(index + 1)[0] : source.length();
            String clause = source.substring(positions[0], end).strip();
            String route = ApplicationContractFormat.normalizeEndpoint(paths.get(index), basePath, "Explicit user endpoint");
            String method = methods.get(index);
            String operation = first(OPERATION, source.substring(positions[1], end));
            var query = new LinkedHashMap<String, String>();
            var queries = QUERY.matcher(clause);
            while (queries.find()) {
                String name = queries.group(2);
                if (!Set.of("parameter", "parameters", "string", "integer", "number", "boolean", "uuid").contains(name.toLowerCase(Locale.ROOT))) {
                    query.put(name, queries.group(1) == null ? "" : queries.group(1).toLowerCase(Locale.ROOT));
                }
            }
            var suffix = QUERY_SUFFIX.matcher(source.substring(positions[1], end));
            if (suffix.find()) {
                for (String pair : suffix.group().substring(1).split("&")) {
                    String name = pair.split("=", 2)[0];
                    if (name.matches("[A-Za-z_$][A-Za-z0-9_$]*")) query.putIfAbsent(name, "");
                }
            }
            String roles = first(ROLES, clause);
            var roleSet = new java.util.TreeSet<String>();
            if (!roles.isEmpty()) roleSet.addAll(Arrays.asList(roles.split(",? and |,\\s*")));
            result.add(new Requirement(id(method + " " + route + "\n" + clause), clause, method, route, operation,
                    java.util.Collections.unmodifiableMap(query),
                    globalBearer || BEARER.matcher(clause).find() ? "Bearer" : "", roleSet));
        }
        return new RequirementsCoverage(result);
    }

    static RequirementsCoverage extracted(ObjectMapper mapper, String source, String response) {
        JsonNode json;
        try {
            json = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(response);
        } catch (JsonProcessingException | IllegalArgumentException exception) {
            throw new IllegalArgumentException("Requirements extraction must return the operations JSON object.");
        }
        if (!json.isObject() || json.size() != 1 || !json.path("operations").isArray() || json.path("operations").isEmpty()) {
            throw new IllegalArgumentException("Requirements extraction needs at least one source-backed operation.");
        }
        var requirements = new ArrayList<Requirement>();
        for (JsonNode operation : json.path("operations")) {
            String quote = operation.asText("").strip();
            if (!operation.isTextual() || quote.isEmpty() || !source.contains(quote)) {
                throw new IllegalArgumentException("Each extracted operation must be an exact, nonempty quote from the user description.");
            }
            requirements.add(new Requirement(id(quote), quote, "", "", "", Map.of(),
                    GLOBAL_BEARER.matcher(source).find() || BEARER.matcher(quote).find() ? "Bearer" : "", Set.of()));
        }
        var result = new RequirementsCoverage(requirements);
        if (result.requirements.size() != requirements.size()) {
            throw new IllegalArgumentException("Requirements extraction must list each source operation once.");
        }
        return result;
    }

    boolean isEmpty() {
        return requirements.isEmpty();
    }

    String prompt() {
        var out = new StringBuilder();
        for (Requirement requirement : requirements.values()) {
            out.append(requirement.id()).append(" ").append(requirement.explicitEndpoint()
                    ? requirement.method() + " " + requirement.route() : "source-backed operation, route to be designed")
                    .append(" | query names: ").append(requirement.query().keySet())
                    .append(" | source: ").append(requirement.source()).append('\n');
        }
        return out.toString();
    }

    List<String> ids() {
        return List.copyOf(requirements.keySet());
    }

    List<String> explicitValues(List<String> ids, boolean methods) {
        var values = ids.stream().map(requirements::get).toList();
        if (values.stream().anyMatch(requirement -> !requirement.explicitEndpoint())) return List.of();
        return values.stream().map(requirement -> methods ? requirement.method() : requirement.route()).distinct().toList();
    }

    boolean hasAuthoritativeOperations(List<String> ids) {
        return ids.stream().map(requirements::get).allMatch(requirement -> requirement.explicitEndpoint()
                && !requirement.operation().isEmpty());
    }

    String authoritativeOperation(String method, String route, List<String> references) {
        var operations = references.stream().map(requirements::get).filter(java.util.Objects::nonNull)
                .filter(requirement -> method.equals(requirement.method()) && route.equals(requirement.route()))
                .map(Requirement::operation).filter(operation -> !operation.isEmpty()).distinct().toList();
        if (operations.size() > 1) {
            throw new IllegalArgumentException("Conflicting source operation IDs for the same endpoint.");
        }
        return operations.isEmpty() ? null : operations.getFirst();
    }

    List<String> endpointProblems(ContractGenerationPlan.Endpoint endpoint) {
        var problems = new ArrayList<String>();
        var seen = new HashSet<String>();
        var definition = endpoint.definition();
        String label = endpoint.key() + " " + definition.path("method").asText() + " "
                + ApplicationContractFormat.diagnosticPath(definition.path("route").asText());
        for (String id : endpoint.requirementIds()) {
            Requirement requirement = requirements.get(id);
            if (requirement == null || !seen.add(id)) {
                problems.add(label + " has an unknown or duplicate requirement ID.");
                continue;
            }
            if (requirement.explicitEndpoint()) {
                if (!requirement.method().equals(definition.path("method").asText())) {
                    problems.add(label + " must use " + requirement.method() + " for " + id + ".");
                }
                if (!requirement.route().equals(definition.path("route").asText())) {
                    problems.add(label + " must preserve " + ApplicationContractFormat.diagnosticPath(requirement.route())
                            + " for " + id + "; query parameters do not belong in the path.");
                }
                if (!requirement.operation().isEmpty() && !requirement.operation().equals(definition.path("operationId").asText())) {
                    problems.add(label + " must preserve the explicit operation ID for " + id + ".");
                }
            }
            if (!requirement.authentication().isEmpty() && !requirement.authentication().equals(definition.path("authentication").asText())) {
                problems.add(label + " must preserve " + requirement.authentication() + " authentication for " + id + ".");
            }
            if (!requirement.roles().isEmpty()) {
                var actual = new HashSet<>(Arrays.asList(definition.path("roles").asText().split("[,;/\\s]+")));
                actual.remove("and");
                if (!actual.equals(requirement.roles())) problems.add(label + " must preserve the explicit allowed roles for " + id + ".");
            }
            if (requiresAuthorization(requirement) && definition.path("authorization").asText().isBlank()) {
                problems.add(label + " must declare the source authorization rule for " + id + ".");
            }
        }
        return problems;
    }

    String sourceFor(ContractGenerationPlan.Endpoint endpoint) {
        return endpoint.requirementIds().stream()
                .map(id -> requirements.get(id).source()).collect(java.util.stream.Collectors.joining("\n"));
    }

    Map<String, String> explicitQueries(ContractGenerationPlan.Endpoint endpoint) {
        var result = new java.util.TreeMap<String, String>();
        for (String id : endpoint.requirementIds()) {
            requirements.get(id).query().forEach((name, type) -> {
                if (endpoint.placeholders().contains(name)) {
                    throw new IllegalArgumentException(endpoint.key() + " declares " + name + " as both path and query.");
                }
                result.merge(name, type, (left, right) -> {
                    if (!left.isEmpty() && !right.isEmpty() && !left.equals(right)) {
                        throw new IllegalArgumentException(endpoint.key() + " has conflicting query types for " + name + ".");
                    }
                    return left.isEmpty() ? right : left;
                });
            });
        }
        result.replaceAll((name, type) -> type.isEmpty() ? "string" : type);
        return result;
    }

    void validateMetadata(ContractGenerationPlan.Inventory inventory, JsonNode data) {
        for (var endpoint : inventory.endpoints()) {
            var actual = new LinkedHashMap<String, String>();
            for (JsonNode query : data.path("endpoints").path(endpoint.key()).path("queryParameters")) {
                actual.put(query.path("name").asText(), query.path("type").asText());
            }
            for (String id : endpoint.requirementIds()) {
                requirements.get(id).query().forEach((name, type) -> {
                    if (!actual.containsKey(name) || (!type.isEmpty() && !type.equals(actual.get(name)))) {
                        throw new IllegalArgumentException(endpoint.key() + " must preserve query parameter " + name
                                + (type.isEmpty() ? "" : " of type " + type) + " for " + id + ".");
                    }
                });
            }
        }
    }

    static JsonNode readMetadata(ObjectMapper mapper, String json) {
        try {
            return mapper.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Endpoint metadata must be valid JSON.");
        }
    }

    private static boolean requiresAuthorization(Requirement requirement) {
        String source = requirement.source().toLowerCase(Locale.ROOT);
        return source.contains("must match the jwt subject") || source.contains("only for their own")
                || source.contains("ownership") || source.contains("only for assigned");
    }

    private static String first(Pattern pattern, String text) {
        var match = pattern.matcher(text);
        return match.find() ? match.group(1) : "";
    }

    private static String id(String source) {
        try {
            return "R-" + HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(source.getBytes(StandardCharsets.UTF_8)), 0, 6);
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
