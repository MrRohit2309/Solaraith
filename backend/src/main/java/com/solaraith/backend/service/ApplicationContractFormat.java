package com.solaraith.backend.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Set;
import javax.lang.model.SourceVersion;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

final class ApplicationContractFormat {
    static final String PATH = "docs/application-contract.md";
    static final String ORIGINS = "Frontend and Backend Origins";
    static final String ROUTES = "HTTP Methods and Routes";
    static final String DATABASE = "PostgreSQL Database Schema";
    static final String SIGNATURES = "Java Service Signatures";
    static final List<String> SECTIONS = List.of(ORIGINS, ROUTES, DATABASE, SIGNATURES);
    static final List<String> METHODS = List.of("GET", "HEAD", "OPTIONS", "POST", "PUT", "PATCH", "DELETE");
    static final List<String> AUTH = List.of("none", "Bearer", "Basic", "cookie", "caller-managed custom");
    private static final List<String> ROUTE_FIELDS = List.of("method", "route", "authentication", "roles",
            "authorization", "requestFields", "responseFields", "operationId", "serviceMethod",
            "pathParameterTypes", "queryParameters", "requestBodyType", "returnType", "businessOperation", "requirementReferences");
    private static final List<String> TABLE_FIELDS = List.of("table", "columns");
    private static final List<String> ROOT_FIELDS = List.of("frontendOrigin", "routes", "tables");
    static final Pattern ROUTE = Pattern.compile(
            "^/(?:(?:[A-Za-z0-9._~-]+|\\{[A-Za-z][A-Za-z0-9_]*\\})"
                    + "(?:/(?:[A-Za-z0-9._~-]+|\\{[A-Za-z][A-Za-z0-9_]*\\}))*/?)?$");
    private static final Pattern OPERATION_ID = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*");
    private static final List<String> PARAMETER_FIELDS = List.of("name", "type");
    static final List<String> SCALAR_TYPES = List.of("string", "integer", "number", "boolean", "uuid");
    static final List<String> DATA_TYPES =
            List.of("none", "string", "integer", "number", "boolean", "uuid", "object", "array");
    private ApplicationContractFormat() {}

    static String render(ObjectMapper mapper, String json, String basePath, String backendOrigin) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Application contract data is missing.");
        }
        JsonNode data;
        try {
            data = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
                    .with(JsonParser.Feature.STRICT_DUPLICATE_DETECTION).readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalArgumentException("Application contract data must be a single valid JSON object.");
        }
        var errors = new Problems();
        checkObject(data, ROOT_FIELDS, "Contract", errors);
        String frontendOrigin = field(data, "frontendOrigin", "Contract", true, errors);
        if (!frontendOrigin.isEmpty()) {
            try {
                ContractDrivenApiClientGenerator.validateOrigin("frontend", frontendOrigin);
            } catch (IllegalArgumentException exception) {
                errors.add(exception.getMessage());
            }
        }
        var backendRows = new StringBuilder();
        var frontendRows = new StringBuilder();
        var backendSignatures = new StringBuilder();
        var frontendSignatures = new StringBuilder();
        var operations = new HashSet<String>();
        var endpoints = new HashSet<String>();
        var signatures = new HashSet<String>();
        int number = 0;
        for (JsonNode route : rows(data, "routes", errors)) {
            String label = "Route " + ++number;
            checkObject(route, ROUTE_FIELDS, label, errors);
            String method = field(route, "method", label, true, errors);
            String path = normalizeRoute(field(route, "route", label, true, errors), basePath, label, errors);
            String auth = field(route, "authentication", label, true, errors);
            if (!METHODS.contains(method)) errors.add(label + " must use a supported HTTP method.");
            if (!path.isEmpty() && !endpoints.add(method + " " + path.replaceAll("\\{[^}]+}", "{}"))) {
                errors.add(label + " collides with another endpoint after route normalization.");
            }
            if (!AUTH.contains(auth)) errors.add(label + " must explicitly select a supported authentication transport.");
            String business = route.has("businessOperation")
                    ? field(route, "businessOperation", label, true, errors) : "";
            String references = route.has("requirementReferences")
                    ? field(route, "requirementReferences", label, true, errors) : "";
            String roles = field(route, "roles", label, false, errors);
            String authorization = field(route, "authorization", label, false, errors);
            String request = field(route, "requestFields", label, false, errors);
            String response = field(route, "responseFields", label, false, errors);
            String operation = field(route, "operationId", label, false, errors);
            String service = field(route, "serviceMethod", label, true, errors);
            if (!javaIdentifier(service)) errors.add(label + " serviceMethod must be a Java identifier.");
            String body = type(route, "requestBodyType", label, errors);
            String returns = type(route, "returnType", label, errors);
            if (!body.equals("none") && Set.of("GET", "HEAD").contains(method)) {
                errors.add(label + " must use requestBodyType none for GET and HEAD.");
            }
            Map<String, String> pathTypes = new LinkedHashMap<>();
            ContractDrivenApiClientGenerator.routeParameters(path).keySet().forEach(name -> pathTypes.put(name, "string"));
            Map<String, String> queryTypes = new java.util.TreeMap<>();
            String routeContext = label + " " + (METHODS.contains(method) ? method : "<invalid method>") + " "
                    + diagnosticPath(path) + ":";
            readParameterTypes(route.path("pathParameterTypes"), true, routeContext, pathTypes, queryTypes, errors);
            readParameterTypes(route.path("queryParameters"), false, routeContext, pathTypes, queryTypes, errors);
            for (String name : pathTypes.keySet()) {
                if (!javaIdentifier(name) || (!operation.isBlank() && !ContractDrivenApiClientGenerator.validPathBinding(name))) {
                    errors.add(routeContext + " path parameter " + diagnosticName(name)
                            + " is incompatible with Java or TypeScript; use a non-reserved identifier.");
                }
            }
            var javaArguments = new ArrayList<String>();
            pathTypes.forEach((name, value) -> javaArguments.add(javaType(value) + " " + name));
            queryTypes.forEach((name, value) -> javaArguments.add(javaType(value) + " " + name));
            if (!body.equals("none")) javaArguments.add(javaType(body) + " body");
            if (!body.equals("none") && (pathTypes.containsKey("body") || queryTypes.containsKey("body"))) {
                errors.add(label + " reserves parameter name body for the request body.");
            }
            var parameterTypes = new ArrayList<>(pathTypes.values());
            parameterTypes.addAll(queryTypes.values());
            if (!body.equals("none")) parameterTypes.add(body);
            if (!signatures.add(service + parameterTypes)) {
                errors.add(label + " duplicates a Java service signature; use a distinct method or parameter types.");
            }
            String queryNames = parameterTypes(queryTypes);
            String pathMetadata = parameterTypes(pathTypes);
            row(backendRows, method, path, auth, roles, authorization, business, references, pathMetadata, queryNames, body, request, returns, response);
            backendSignatures.append(javaType(returns)).append(' ').append(service).append('(')
                    .append(String.join(", ", javaArguments)).append(");\n");
            if (!operation.isBlank()) {
                if (!ContractDrivenApiClientGenerator.validOperationId(operation)) errors.add(label + " has an invalid operationId.");
                if (!operations.add(operation)) errors.add(label + " duplicates an operationId.");
                row(frontendRows, method, path, operation, auth, roles, authorization, business, references, pathMetadata, queryNames, body, request, returns, response);
                frontendSignatures.append(operation).append('(')
                        .append(String.join(", ", ContractDrivenApiClientGenerator.clientArguments(path, pathTypes, queryTypes, body, auth)))
                        .append("): ").append(promiseType(returns)).append('\n');
            }
        }
        if (frontendRows.isEmpty()) errors.add("Declare at least one frontend operation.");
        var tables = new StringBuilder();
        number = 0;
        for (JsonNode table : rows(data, "tables", errors)) {
            String label = "Table " + ++number;
            checkObject(table, TABLE_FIELDS, label, errors);
            String name = field(table, "table", label, true, errors);
            if (!name.matches("[A-Za-z_][A-Za-z0-9_]*")) errors.add(label + " must have a valid table name.");
            row(tables, name, field(table, "columns", label, true, errors));
        }
        if (!errors.isEmpty()) throw new IllegalArgumentException(errors.message());

        return """
                API base path: %s
                ## %s
                | Component | Origin |
                | --- | --- |
                | Frontend | %s |
                | Backend | %s |
                ## %s
                ### Backend
                | HTTP Method | Route | Authentication | Roles | Authorization | Business Operation | Requirements | Path Parameter Types | Query Parameters | Request Body Type | JSON Request Fields | Return Type | JSON Response Fields |
                | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
                %s### Frontend
                | HTTP Method | Route | Operation ID | Authentication | Roles | Authorization | Business Operation | Requirements | Path Parameter Types | Query Parameters | Request Body Type | JSON Request Fields | Return Type | JSON Response Fields |
                | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
                %s## %s
                | Table | Columns |
                | --- | --- |
                %s## %s
                ### Frontend
                %s### Backend
                %s""".formatted(basePath.isEmpty() ? "/" : basePath, ORIGINS, frontendOrigin, backendOrigin,
                        ROUTES, backendRows, frontendRows, DATABASE, tables, SIGNATURES,
                        frontendSignatures, backendSignatures);
    }

    private static String parameterTypes(Map<String, String> parameters) {
        return parameters.entrySet().stream().map(parameter -> parameter.getKey() + ": " + parameter.getValue())
                .collect(Collectors.joining(", "));
    }

    static boolean validScalarType(String type) {
        return SCALAR_TYPES.contains(type);
    }

    static String normalizeEndpoint(String route, String basePath, String label) {
        var errors = new Problems();
        String normalized = normalizeRoute(route, basePath, label, errors);
        if (!errors.isEmpty()) throw new IllegalArgumentException(errors.message());
        return normalized;
    }

    private static String normalizeRoute(String route, String basePath, String label, Problems errors) {
        if (!ContractDrivenApiClientGenerator.validRoute(route)) {
            errors.add(label + " must use an absolute-path route without dot segments, a query, or fragment.");
            return "";
        }
        if (basePath.isEmpty()) return route;
        if (route.startsWith(basePath + "/")) route = route.substring(basePath.length());
        if (route.equals(basePath) || route.startsWith(basePath + "/")) {
            errors.add(label + " has an ambiguous base path; supply the relative route with only one API prefix.");
            return "";
        }
        return route;
    }

    private static void readParameterTypes(JsonNode declarations, boolean pathMetadata, String context,
            Map<String, String> path, Map<String, String> query, Problems errors) {
        String field = pathMetadata ? "pathParameterTypes" : "queryParameters";
        if (!declarations.isArray()) {
            errors.add(context + " " + field + " must be an array; use [] if empty.");
            return;
        }
        var names = new HashSet<String>();
        String expected = path.isEmpty() ? "none" : path.keySet().stream().limit(6)
                .map(ApplicationContractFormat::diagnosticName).collect(Collectors.joining(", "));
        for (JsonNode parameter : declarations) {
            checkObject(parameter, PARAMETER_FIELDS, context + " " + field + " entry", errors);
            String name = field(parameter, "name", context + " " + field + " entry", true, errors);
            String type = field(parameter, "type", context + " " + field + " entry", true, errors);
            String label = context + " " + field + " parameter " + diagnosticName(name) + " (path placeholders: " + expected + ")";
            if (!javaIdentifier(name)) {
                errors.add(label + " must use a valid Java identifier.");
            } else if (!names.add(name)) {
                errors.add(label + " is duplicated; declare it once.");
            } else if (!SCALAR_TYPES.contains(type)) {
                errors.add(label + " must use string, integer, number, boolean, or uuid.");
            } else if (pathMetadata && !path.containsKey(name)) {
                errors.add(label + " does not match a placeholder; remove it or use the exact name.");
            } else if (!pathMetadata && path.containsKey(name)) {
                errors.add(label + " conflicts with a path placeholder; remove the query declaration or use a distinct query name.");
            } else if (pathMetadata) {
                path.put(name, type);
            } else {
                query.put(name, type);
            }
        }
    }

    private static String diagnosticName(String name) {
        return OPERATION_ID.matcher(name).matches() && name.length() <= 40 ? name : "<invalid name>";
    }

    static String diagnosticPath(String path) {
        if (path.isEmpty()) return "<invalid route>";
        return java.util.Arrays.stream(path.split("/", -1)).limit(8)
                .map(segment -> segment.length() > 32 ? "[redacted]" : segment)
                .collect(Collectors.joining("/"));
    }

    static boolean javaIdentifier(String value) {
        return OPERATION_ID.matcher(value).matches() && SourceVersion.isName(value)
                && !Set.of("var", "yield", "record", "sealed", "permits").contains(value);
    }

    private static String type(JsonNode route, String key, String label, Problems errors) {
        String value = field(route, key, label, true, errors).toLowerCase(Locale.ROOT);
        if (DATA_TYPES.contains(value)) return value;
        errors.add(label + " " + key + " must use a schema data type.");
        return "none";
    }

    private static String javaType(String type) {
        return switch (type) {
            case "string" -> "String";
            case "integer" -> "Long";
            case "number" -> "Double";
            case "boolean" -> "Boolean";
            case "uuid" -> "java.util.UUID";
            case "object" -> "java.util.Map<String, Object>";
            case "array" -> "java.util.List<Object>";
            default -> "void";
        };
    }

    private static String promiseType(String type) {
        return type.equals("none") ? "Promise<undefined>" : "Promise<" + typeScriptType(type) + " | undefined>";
    }

    static boolean validDataType(String type) {
        return DATA_TYPES.contains(type);
    }

    static String typeScriptType(String type) {
        return switch (type) {
            case "string", "uuid" -> "string";
            case "integer", "number" -> "number";
            case "boolean" -> "boolean";
            case "object" -> "Record<string, unknown>";
            case "array" -> "unknown[]";
            case "none" -> "undefined";
            default -> "unknown";
        };
    }

    private static final class Problems {
        private static final Pattern ROW = Pattern.compile("^(Route|Table) (\\d+) (.*)$");
        private final Map<String, List<String>> messages = new LinkedHashMap<>();

        void add(String problem) {
            var row = ROW.matcher(problem);
            if (row.matches()) {
                messages.computeIfAbsent(row.group(1) + " " + row.group(3), key -> new ArrayList<>()).add(row.group(2));
            } else {
                messages.computeIfAbsent(problem, key -> new ArrayList<>());
            }
        }

        boolean isEmpty() {
            return messages.isEmpty();
        }

        String message() {
            var result = new ArrayList<String>();
            messages.forEach((problem, numbers) -> result.add(numbers.isEmpty() ? problem
                    : problem.replaceFirst(" ", " [" + String.join(",", numbers.stream().distinct().limit(8).toList())
                            + (numbers.stream().distinct().count() > 8 ? ",…" : "") + "] ")));
            var summary = new StringBuilder();
            for (String problem : result) {
                if (summary.length() + problem.length() > 1100) {
                    return summary + " Additional validation issues omitted.";
                }
                if (!summary.isEmpty()) summary.append(' ');
                summary.append(problem);
            }
            return summary.toString();
        }
    }

    private static void checkObject(JsonNode node, List<String> fields, String label, Problems errors) {
        if (!node.isObject()) errors.add(label + " must be an object.");
        for (Iterator<String> names = node.fieldNames(); names.hasNext();) {
            if (!fields.contains(names.next())) {
                errors.add(label + " contains unsupported properties.");
                break;
            }
        }
    }

    private static Iterable<JsonNode> rows(JsonNode object, String name, Problems errors) {
        JsonNode array = object.path(name);
        if (array.isArray() && !array.isEmpty()) return array;
        errors.add("Contract " + name + " must be a nonempty array.");
        return List.of();
    }

    private static String field(JsonNode object, String name, String label, boolean nonblank, Problems errors) {
        JsonNode node = object.path(name);
        String value = node.asText("").strip();
        if (!node.isTextual() || (nonblank && value.isBlank())
                || node.asText("").codePoints().anyMatch(character -> Character.isISOControl(character)
                        || character == '|' || character == 0x2028 || character == 0x2029)) {
            errors.add(label + " " + name + " must be " + (nonblank ? "a nonempty" : "a") + " single-line string.");
            return "";
        }
        return value;
    }

    private static void row(StringBuilder out, String... cells) {
        out.append("| ").append(String.join(" | ", cells)).append(" |\n");
    }

}
