package com.solaraith.backend.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

final class ContractGenerationPlan {
    private static final Map<String, Object> STRING = Map.of("type", "string");
    private static final Map<String, Object> NAME = Map.of("type", "string", "pattern", "^[A-Za-z_$][A-Za-z0-9_$]*$");
    private static final Map<String, Object> OPERATION = Map.of("type", "string", "pattern", "^([A-Za-z_$][A-Za-z0-9_$]*)?$");
    private static final Map<String, Object> QUERY = Map.of("type", "array", "items", object(Map.of(
            "name", NAME, "type", choice(ApplicationContractFormat.SCALAR_TYPES))));
    private static final Map<String, Object> TABLES = array(object(Map.of("table", NAME, "columns", STRING)));
    private static final Map<String, Object> INVENTORY_ENDPOINT = object(Map.of(
            "method", choice(ApplicationContractFormat.METHODS),
            "route", Map.of("type", "string", "pattern", ApplicationContractFormat.ROUTE.pattern()),
            "operationId", OPERATION, "businessOperation", STRING,
            "authentication", choice(ApplicationContractFormat.AUTH), "roles", STRING, "authorization", STRING));
    static final Map<String, Object> INVENTORY_SCHEMA = object(Map.of(
            "frontendOrigin", STRING, "routes", array(INVENTORY_ENDPOINT)));
    private static final Set<String> INVENTORY_FIELDS = Set.of(
            "method", "route", "operationId", "businessOperation", "authentication", "roles", "authorization");
    private static final Set<String> METADATA_FIELDS = Set.of("serviceMethod", "queryParameters",
            "requestBodyType", "returnType", "requestFields", "responseFields");
    private static final List<String> PATH_TYPE_CHOICES = java.util.stream.Stream.concat(
            java.util.stream.Stream.of("default"), ApplicationContractFormat.SCALAR_TYPES.stream()).toList();

    record Endpoint(String key, ObjectNode definition, List<String> placeholders, List<String> requirementIds) {
        String identity() {
            return definition.path("method").asText() + " " + definition.path("route").asText().replaceAll("\\{[^}]+}", "{}");
        }
    }

    record Inventory(String frontendOrigin, List<Endpoint> endpoints) {
        String promptInventory() {
            var result = new StringBuilder();
            for (Endpoint endpoint : endpoints) {
                result.append(endpoint.key()).append(": ").append(endpoint.definition()).append('\n');
            }
            return result.toString();
        }

        String batch() {
            return endpoints.getFirst().key() + ".." + endpoints.getLast().key();
        }
    }

    private ContractGenerationPlan() {}

    static Map<String, Object> coverageSchema(RequirementsCoverage coverage, List<String> ids) {
        var fields = new LinkedHashMap<String, Object>();
        INVENTORY_FIELDS.forEach(field -> fields.put(field, switch (field) {
            case "method" -> choice(ApplicationContractFormat.METHODS);
            case "route" -> Map.of("type", "string", "pattern", ApplicationContractFormat.ROUTE.pattern());
            case "operationId" -> OPERATION;
            case "authentication" -> choice(ApplicationContractFormat.AUTH);
            default -> STRING;
        }));
        var methods = coverage.explicitValues(ids, true);
        var routes = coverage.explicitValues(ids, false);
        if (!methods.isEmpty()) fields.put("method", choice(methods));
        if (!routes.isEmpty()) fields.put("route", choice(routes));
        fields.put("requirementIds", array(choice(ids)));
        if (coverage.hasAuthoritativeOperations(ids)) fields.remove("operationId");
        return object(Map.of("frontendOrigin", STRING, "routes", array(object(fields))));
    }

    static Inventory readInventory(ObjectMapper mapper, String data, String basePath) {
        return readInventory(mapper, data, basePath, false);
    }

    static Inventory readInventory(ObjectMapper mapper, String data, String basePath, boolean traceable) {
        return readInventory(mapper, data, basePath, traceable, null);
    }

    static Inventory readInventory(ObjectMapper mapper, String data, String basePath, boolean traceable,
            RequirementsCoverage coverage) {
        ObjectNode root = readObject(mapper, data, "Route inventory");
        exactFields(root, Set.of("frontendOrigin", "routes"), "Route inventory");
        String origin = text(root, "frontendOrigin", "Route inventory");
        ContractDrivenApiClientGenerator.validateOrigin("frontend", origin);
        JsonNode routes = root.path("routes");
        if (!routes.isArray() || routes.isEmpty()) throw invalid("Route inventory must contain endpoints.");
        var endpoints = new ArrayList<Endpoint>();
        var identities = new HashSet<String>();
        var operations = new HashSet<String>();
        for (JsonNode entry : routes) {
            String key = "endpoint" + (endpoints.size() + 1);
            Set<String> fields = new HashSet<>(INVENTORY_FIELDS);
            if (traceable) fields.add("requirementIds");
            if (coverage != null && !entry.has("operationId")) fields.remove("operationId");
            exactFields(entry, fields, key);
            var references = new ArrayList<String>();
            if (traceable) {
                JsonNode ids = entry.path("requirementIds");
                if (!ids.isArray() || ids.isEmpty()) throw invalid(key + " must reference one or more requirements.");
                for (JsonNode id : ids) {
                    if (!id.isTextual()) throw invalid(key + " requirement IDs must be strings.");
                    references.add(id.asText());
                }
            }
            String method = text(entry, "method", key);
            if (!ApplicationContractFormat.METHODS.contains(method)) throw invalid(key + " must use a supported HTTP method.");
            String path = ApplicationContractFormat.normalizeEndpoint(text(entry, "route", key), basePath, key);
            String label = key + " " + method + " " + ApplicationContractFormat.diagnosticPath(path);
            if (!identities.add(method + " " + path.replaceAll("\\{[^}]+}", "{}"))) {
                throw invalid(label + " collides with another normalized route.");
            }
            String authoritative = coverage == null ? null : coverage.authoritativeOperation(method, path, references);
            String operation = authoritative != null ? authoritative : text(entry, "operationId", label);
            if (!operation.isEmpty() && (!ContractDrivenApiClientGenerator.validOperationId(operation)
                    || !operations.add(operation))) {
                throw invalid(label + " must use a unique valid operationId.");
            }
            if (text(entry, "businessOperation", label).isBlank()) throw invalid(label + " must describe the business operation.");
            if (!ApplicationContractFormat.AUTH.contains(text(entry, "authentication", label))) {
                throw invalid(label + " must declare a supported authentication transport.");
            }
            text(entry, "roles", label);
            text(entry, "authorization", label);
            var placeholders = List.copyOf(ContractDrivenApiClientGenerator.routeParameters(path).keySet());
            if (placeholders.stream().anyMatch(name -> !ApplicationContractFormat.javaIdentifier(name)
                    || (!operation.isEmpty() && !ContractDrivenApiClientGenerator.validPathBinding(name)))) {
                throw invalid(label + " contains an invalid path parameter identifier.");
            }
            ObjectNode definition = ((ObjectNode) entry).deepCopy();
            definition.put("route", path);
            definition.put("operationId", operation);
            endpoints.add(new Endpoint(key, definition, placeholders, List.copyOf(references)));
        }
        if (!traceable && operations.isEmpty()) throw invalid("Route inventory needs at least one frontend operationId.");
        return new Inventory(origin, List.copyOf(endpoints));
    }

    static String assemble(ObjectMapper mapper, Inventory inventory, String response, String basePath, String backendOrigin) {
        ObjectNode metadata = readObject(mapper, response, "Endpoint metadata");
        exactFields(metadata, Set.of("endpoints", "tables"), "Endpoint metadata");
        var keys = new HashSet<String>();
        inventory.endpoints().forEach(endpoint -> keys.add(endpoint.key()));
        JsonNode endpointData = metadata.path("endpoints");
        exactFields(endpointData, keys, "Endpoint metadata batch " + inventory.batch());
        ObjectNode canonical = mapper.createObjectNode().put("frontendOrigin", inventory.frontendOrigin());
        canonical.set("tables", metadata.path("tables"));
        var routes = canonical.putArray("routes");
        for (Endpoint endpoint : inventory.endpoints()) {
            JsonNode data = endpointData.path(endpoint.key());
            String label = endpoint.key() + " " + endpoint.definition().path("method").asText() + " "
                    + ApplicationContractFormat.diagnosticPath(endpoint.definition().path("route").asText());
            var fields = new HashSet<>(METADATA_FIELDS);
            if (!endpoint.placeholders().isEmpty()) fields.add("pathTypes");
            exactFields(data, fields, label);
            ObjectNode route = endpoint.definition().deepCopy();
            route.remove("requirementIds");
            if (!endpoint.requirementIds().isEmpty()) {
                route.put("requirementReferences", String.join(", ", endpoint.requirementIds()));
            }
            for (String field : METADATA_FIELDS) route.set(field, data.path(field));
            var overrides = route.putArray("pathParameterTypes");
            if (!endpoint.placeholders().isEmpty()) {
                JsonNode pathTypes = data.path("pathTypes");
                exactFields(pathTypes, Set.copyOf(endpoint.placeholders()), label + " pathTypes");
                for (String name : endpoint.placeholders()) {
                    String type = text(pathTypes, name, label + " pathTypes");
                    if (!PATH_TYPE_CHOICES.contains(type)) throw invalid(label + " pathTypes " + name + " must use a scalar or default.");
                    if (!type.equals("default")) overrides.addObject().put("name", name).put("type", type);
                }
            }
            routes.add(route);
        }
        return ApplicationContractFormat.render(mapper, canonical.toString(), basePath, backendOrigin);
    }

    static final Map<String, Object> TABLE_SCHEMA = object(Map.of("tables", TABLES));

    static ObjectNode readTables(ObjectMapper mapper, String response) {
        ObjectNode data = readObject(mapper, response, "Database metadata");
        exactFields(data, Set.of("tables"), "Database metadata");
        JsonNode tables = data.path("tables");
        if (!tables.isArray() || tables.isEmpty()) throw invalid("Database metadata must provide at least one table.");
        var names = new HashSet<String>();
        for (JsonNode table : tables) {
            exactFields(table, Set.of("table", "columns"), "Database table");
            if (!text(table, "table", "Database table").matches("[A-Za-z_][A-Za-z0-9_]*")
                    || !names.add(table.path("table").asText().toLowerCase(java.util.Locale.ROOT))
                    || text(table, "columns", "Database table").isBlank()) {
                throw invalid("Each database table needs a unique identifier and a nonempty columns declaration.");
            }
        }
        return data;
    }

    static final class EndpointUnit {
        private final Endpoint endpoint;
        private final String source;
        private final String label;
        private final Map<String, String> explicitQueries;
        private final Map<String, String> knownPathTypes = new LinkedHashMap<>();
        private final Map<String, Object> properties = new LinkedHashMap<>();
        private final String service;
        private final String fixedBody;
        private final String fixedReturn;
        private final String status;

        EndpointUnit(Endpoint endpoint, RequirementsCoverage coverage) {
            this.endpoint = endpoint;
            source = coverage.sourceFor(endpoint);
            String method = endpoint.definition().path("method").asText();
            label = endpoint.key() + " " + method + " "
                    + ApplicationContractFormat.diagnosticPath(endpoint.definition().path("route").asText());
            String operation = endpoint.definition().path("operationId").asText();
            service = ApplicationContractFormat.javaIdentifier(operation) ? operation : "";
            explicitQueries = coverage.explicitQueries(endpoint);
            boolean forbidsBody = Set.of("GET", "HEAD").contains(method);
            String requestSource = source.split("(?i)\\bresponse\\b", 2)[0];
            boolean explicitBody = java.util.regex.Pattern.compile("(?i)\\b(?:requires (?:a )?request body|request body (?:with|is)|JSON object with)\\b").matcher(requestSource).find();
            boolean noBody = java.util.regex.Pattern.compile("(?i)\\bno (?:request )?body\\b").matcher(source).find();
            if (explicitBody && (forbidsBody || noBody)) {
                throw invalid(label + " has contradictory source request-body requirements.");
            }
            fixedBody = forbidsBody || noBody ? "none" : explicitBody ? "object" : "";
            var statusMatch = java.util.regex.Pattern.compile("(?i)\\bHTTP (204|205)\\b").matcher(source);
            status = statusMatch.find() ? "HTTP " + statusMatch.group(1) : "";
            var response = java.util.regex.Pattern.compile("(?i)\\bresponse (array|object|string|integer|number|boolean|uuid)\\b").matcher(source);
            String explicitReturn = response.find() ? response.group(1).toLowerCase(java.util.Locale.ROOT) : "";
            if (!status.isEmpty() && !explicitReturn.isEmpty()) throw invalid(label + " has contradictory source response requirements.");
            fixedReturn = status.isEmpty() ? explicitReturn : "none";

            if (service.isEmpty()) properties.put("serviceMethod", NAME);
            if (explicitQueries.isEmpty()) properties.put("queryParameters", QUERY);
            if (fixedBody.isEmpty()) properties.put("requestBodyType", choice(ApplicationContractFormat.DATA_TYPES));
            if (!fixedBody.equals("none")) properties.put("requestFields", STRING);
            if (fixedReturn.isEmpty()) properties.put("returnType", choice(ApplicationContractFormat.DATA_TYPES));
            if (!fixedReturn.equals("none")) properties.put("responseFields", STRING);
            var overrides = new LinkedHashMap<String, Object>();
            for (String parameter : endpoint.placeholders()) {
                var matcher = java.util.regex.Pattern.compile("(?i)\\b(string|integer|number|boolean|uuid)\\s+"
                        + java.util.regex.Pattern.quote(parameter) + "\\b").matcher(source);
                if (matcher.find()) knownPathTypes.put(parameter, matcher.group(1).toLowerCase(java.util.Locale.ROOT));
                else overrides.put(parameter, choice(PATH_TYPE_CHOICES));
            }
            if (!overrides.isEmpty()) properties.put("pathTypes", object(overrides));
        }

        Map<String, Object> schema() {
            return object(properties);
        }

        String prompt() {
            return """
                    Generate only the requested JSON metadata fields for one endpoint. Use the schema exactly.
                    HTTP method, route, operation ID, roles and authorization are fixed. Do not repeat them.
                    Query parameters must be explicitly needed by this endpoint, never path placeholders.
                    Use [] when no query is required. Request and response fields are concise single-line
                    field and type descriptions, without pipes or secrets. Use default for unknown path types.
                    Endpoint: %s
                    Linked user requirements: %s
                    """.formatted(endpoint.definition(), source);
        }

        ObjectNode read(ObjectMapper mapper, String response) {
            ObjectNode data = readObject(mapper, response, label);
            exactFields(data, properties.keySet(), label);
            ObjectNode result = mapper.createObjectNode();
            String methodName = service.isEmpty() ? text(data, "serviceMethod", label) : service;
            if (!ApplicationContractFormat.javaIdentifier(methodName)) throw invalid(label + " needs a valid Java service method name.");
            result.put("serviceMethod", methodName);
            String body = fixedBody.isEmpty() ? text(data, "requestBodyType", label) : fixedBody;
            String returns = fixedReturn.isEmpty() ? text(data, "returnType", label) : fixedReturn;
            if (!ApplicationContractFormat.validDataType(body) || !ApplicationContractFormat.validDataType(returns)) {
                throw invalid(label + " must use supported request and response types.");
            }
            result.put("requestBodyType", body).put("returnType", returns);
            String requestFields = data.has("requestFields") ? text(data, "requestFields", label) : "";
            if (body.equals("none") && !requestFields.isEmpty()) throw invalid(label + " has request fields without a request body.");
            result.put("requestFields", requestFields);
            result.put("responseFields", data.has("responseFields") ? text(data, "responseFields", label) : status);

            var query = result.putArray("queryParameters");
            if (!explicitQueries.isEmpty()) {
                explicitQueries.forEach((name, type) -> query.addObject().put("name", name).put("type", type));
            } else {
                JsonNode inferred = data.path("queryParameters");
                if (!inferred.isArray()) throw invalid(label + " queryParameters must be an array.");
                var seen = new HashSet<String>();
                for (JsonNode entry : inferred) {
                    exactFields(entry, Set.of("name", "type"), label + " query parameter");
                    String name = text(entry, "name", label);
                    if (!ApplicationContractFormat.javaIdentifier(name) || endpoint.placeholders().contains(name)
                            || (name.equals("body") && !body.equals("none")) || !seen.add(name)
                            || !ApplicationContractFormat.validScalarType(text(entry, "type", label))) {
                        throw invalid(label + " query parameter must have a distinct valid name and scalar type.");
                    }
                    query.add(entry);
                }
            }

            if (!endpoint.placeholders().isEmpty()) {
                ObjectNode types = result.putObject("pathTypes");
                var inferredKeys = new HashSet<>(endpoint.placeholders());
                inferredKeys.removeAll(knownPathTypes.keySet());
                if (!inferredKeys.isEmpty()) exactFields(data.path("pathTypes"), inferredKeys, label + " pathTypes");
                for (String name : endpoint.placeholders()) {
                    String type = knownPathTypes.containsKey(name) ? knownPathTypes.get(name) : text(data.path("pathTypes"), name, label);
                    if (!PATH_TYPE_CHOICES.contains(type)) throw invalid(label + " has an invalid type for path parameter " + name + ".");
                    types.put(name, type);
                }
            }
            return result;
        }
    }

    private static ObjectNode readObject(ObjectMapper mapper, String json, String label) {
        if (json != null && !json.isBlank()) {
            try {
                JsonNode data = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                        .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readTree(json);
                if (data instanceof ObjectNode object) return object;
            } catch (JsonProcessingException ignored) {
                // The response may contain sensitive data. Report only the format error.
            }
        }
        throw invalid(label + " must be a single valid JSON object.");
    }

    private static void exactFields(JsonNode node, Set<String> allowed, String label) {
        if (!node.isObject()) throw invalid(label + " must be an object.");
        var missing = allowed.stream().filter(field -> !node.has(field)).sorted().toList();
        if (!missing.isEmpty()) throw invalid(label + " is missing fields " + missing + ".");
        if (node.size() != allowed.size()) throw invalid(label + " contains unexpected fields; use only " + allowed.stream().sorted().toList() + ".");
    }

    private static String text(JsonNode node, String field, String label) {
        JsonNode value = node.path(field);
        if (!value.isTextual() || value.asText().codePoints().anyMatch(character ->
                Character.isISOControl(character) || character == '|' || character == 0x2028 || character == 0x2029)) {
            throw invalid(label + " " + field + " must be a single-line string without pipe characters.");
        }
        return value.asText().strip();
    }

    private static IllegalArgumentException invalid(String message) {
        return new IllegalArgumentException(message);
    }

    private static Map<String, Object> object(Map<String, ?> properties) {
        return Map.of("type", "object", "required", List.copyOf(properties.keySet()), "additionalProperties", false, "properties", properties);
    }

    private static Map<String, Object> array(Map<String, Object> items) {
        return Map.of("type", "array", "minItems", 1, "items", items);
    }

    private static Map<String, Object> choice(List<String> values) {
        return Map.of("type", "string", "enum", values);
    }
}
