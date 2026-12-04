package com.solaraith.backend.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

/** Standalone synthetic benchmark. Dry run is the default; no application or database is started. */
public final class RemoteProviderBenchmark {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String ROW = "id UUID primary key, label text not null";
    private static final UUID PROJECT = UUID.fromString("702af445-98d8-4615-824e-a42f239bde69");
    private static final UUID WORKFLOW = UUID.fromString("c91c7eaf-6413-46d7-b286-c7cb76702511");

    private record Fixture(String name, String table, String detail, String foreign, String time,
            String collection, String mutation, String method, String list, String write, String parameter,
            String role, String authorization, String query, String field, String rules) {
        String requirements() {
            return """
                    All routes use HTTP Bearer JWT. Frontend origin http://localhost:5173.
                    %s %s (operation %s): optional string query %s; response array with id and label.
                    Allow %s JWTs.
                    %s %s (operation %s): UUID %s; JSON object with %s; response object with id and %s.
                    Allow %s JWTs %s.
                    Database: %s (%s), %s (id UUID primary key, %s UUID not null references %s(id),
                    %s timestamptz not null), unique (%s, %s).
                    """.formatted("GET", collection, list, query, role, method, mutation, write, parameter, field, field,
                    role, authorization, table, ROW, detail, foreign, table, time, foreign, time);
        }
    }

    private static final List<Fixture> FIXTURES = List.of(
            new Fixture("library", "items", "loans", "item_id", "due_at", "/items", "/loans/{loanId}", "PUT",
                    "listItems", "extendLoan", "loanId", "MEMBER", "only for their own loan", "category", "days",
                    "Reject amount <= 0. Read the authoritative loan with repository.find(input.id()). "
                            + "Reject a mismatched owner before saving. Return the repository save of the loan with days increased."),
            new Fixture("telemetry", "sensors", "readings", "sensor_id", "observed_at", "/sensors",
                    "/sensors/{sensorId}/readings", "POST", "listSensors", "recordReading", "sensorId", "TECHNICIAN",
                    "only for assigned sensors", "site", "value",
                    "Reject readings outside -50 through 125 and unassigned sensors before saving. "
                            + "Check repository.assigned(input.id(), input.actorId()). Return the saved reading."));

    private record Unit(String id, GenerationCapability capability, String prompt, Map<String, Object> schema,
            Validator validator) {}

    @FunctionalInterface
    private interface Validator {
        void validate(String response) throws Exception;
    }

    public static void main(String[] args) throws Exception {
        var units = units();
        boolean execute = args.length == 1 && args[0].equals("--execute");
        if (!execute) {
            if (args.length != 0) throw new IllegalArgumentException("Use no arguments for dry run or --execute after approval.");
            System.out.printf("Synthetic permission: %s/%s%n", PROJECT, WORKFLOW);
            System.out.printf("%d independent units; at most %d requests; no remote calls.%n", units.size(), units.size() * 2);
            units.forEach(unit -> System.out.printf("%s %s schema=%s%n", unit.id(), unit.capability(), unit.schema() != null));
            return;
        }
        if (!"true".equals(System.getenv("SOLARAITH_BENCHMARK_ALLOW_NETWORK"))) {
            throw new IllegalStateException("Separately approved benchmark opt-in is required.");
        }
        require(Files.isDirectory(requiredPath("SOLARAITH_BENCHMARK_NODE_MODULES"))
                && Files.isExecutable(requiredPath("SOLARAITH_BENCHMARK_TSC"))
                && Files.isRegularFile(requiredPath("SOLARAITH_BENCHMARK_SQL_VALIDATOR")),
                "Compiler and SQL validation tooling must be available before generation.");
        var parser = new ProcessBuilder("python3", "-c", "import pglast").start();
        if (!parser.waitFor(10, java.util.concurrent.TimeUnit.SECONDS)) {
            parser.destroyForcibly();
            throw new IllegalStateException("Static SQL parser preflight timed out.");
        }
        require(parser.exitValue() == 0, "Install the static SQL parser in the approved isolated Python environment.");
        var env = new StandardEnvironment();
        org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor.applyTo(env);
        for (var unit : units) {
            if (!"openai-compatible".equals(env.getProperty("app.generation.capabilities." + unit.capability().propertyName()
                    + ".provider", env.getProperty("app.generation.default.provider", "")))) {
                throw new IllegalStateException("All benchmark capabilities must explicitly select openai-compatible.");
            }
        }
        env.getPropertySources().addLast(new MapPropertySource("benchmarkDefaults", Map.of(
                "app.generation.default.timeout", Duration.ofSeconds(45).toString())));
        var limits = new RemoteGenerationLimits(env);
        var service = new AiService(null, new OpenAiCompatibleGenerationProvider(env, limits, MAPPER), "llama3.2", env);
        limits.withinWorkflow(PROJECT, WORKFLOW, () -> {
            limits.authorize();
            for (var unit : units) evaluate(service, unit);
        });
    }

    private static void evaluate(AiService service, Unit unit) {
        String feedback = "";
        for (int attempt = 1; attempt <= 2; attempt++) {
            try {
                var result = service.generateArtifact(unit.prompt() + feedback, unit.schema(), "benchmark/" + unit.id(),
                        unit.capability());
                try {
                    require(!"length".equals(result.finishReason()), "Completion reached the output limit.");
                    unit.validator().validate(unfence(result.content()));
                    metric(unit, attempt, result, "PASS", "");
                    return;
                } catch (Exception failure) {
                    String reason = WorkflowArtifactCheckpoint.sanitizeReason(failure.getMessage());
                    metric(unit, attempt, result, "FAIL", reason);
                    feedback = "\nPrevious validation: " + reason;
                }
            } catch (AiService.GenerationFailure failure) {
                System.out.printf("%s attempt=%d provider=%s category=%s%n",
                        unit.id(), attempt, failure.provider(), failure.category());
                if (List.of("BUDGET", "DISABLED", "CONSENT_REQUIRED", "CREDENTIALS", "CONFIGURATION",
                        "HTTP_401", "HTTP_403").contains(failure.category())) throw failure;
            } catch (AiService.GenerationTimeout failure) {
                System.out.printf("%s attempt=%d provider=openai-compatible category=TIMEOUT%n", unit.id(), attempt);
            }
        }
    }

    private static void metric(Unit unit, int attempt, AiService.ArtifactResult result, String outcome, String reason) {
        System.out.printf("%s attempt=%d provider=%s model=%s input=%s output=%s durationMs=%d finish=%s validation=%s %s%n",
                unit.id(), attempt, result.inference().provider(), result.modelName(), result.promptTokens(),
                result.completionTokens(), result.durationMs(), result.finishReason(), outcome, reason);
    }

    private static List<Unit> units() {
        return FIXTURES.stream().flatMap(fixture -> fixtureUnits(fixture).stream()).toList();
    }

    private static List<Unit> fixtureUnits(Fixture fixture) {
        String description = fixture.requirements();
        var coverage = RequirementsCoverage.explicit(description, "/api");
        var fixed = fixedInventory(fixture, coverage);
        var units = new ArrayList<Unit>();
        units.add(new Unit(fixture.name() + "/inventory", GenerationCapability.ROUTE_INVENTORY,
                "Return a JSON route inventory covering every supplied requirement. Solaraith supplies explicit operation IDs.\n"
                        + description + "\n" + coverage.prompt(),
                ContractGenerationPlan.coverageSchema(coverage, coverage.ids()),
                response -> new RouteCoverageRecovery(coverage).accept(
                        ContractGenerationPlan.readInventory(MAPPER, response, "/api", true, coverage))));
        for (var endpoint : fixed.endpoints()) {
            var metadata = new ContractGenerationPlan.EndpointUnit(endpoint, coverage);
            units.add(new Unit(fixture.name() + "/metadata/" + endpoint.key(), GenerationCapability.ENDPOINT_METADATA,
                    metadata.prompt(), metadata.schema(), response -> {
                        var typed = metadata.read(MAPPER, response);
                        String expected = endpoint == fixed.endpoints().getFirst() ? "label" : fixture.field();
                        require(typed.path("responseFields").asText().contains(expected), "Response fields must preserve " + expected + ".");
                        if (endpoint == fixed.endpoints().getLast()) {
                            require(typed.path("requestFields").asText().contains(expected), "Request fields must preserve " + expected + ".");
                        }
                        var partial = new ContractGenerationPlan.Inventory(fixed.frontendOrigin(), List.of(endpoint));
                        String document = contract(fixture, partial, Map.of(endpoint.key(), typed));
                        var client = new ContractDrivenApiClientGenerator();
                        client.validate(client.generate(document), document);
                    }));
        }
        String react = "Return only a React function body rendering an h1 and a list of labels. "
                + "useState and loadRecords(token: string) are imported. loadRecords returns "
                + "Promise<{id:string;label:string}[]>. Use typed list state, user-entered bearer token, a Load button, "
                + "loading status, and catch errors. Key each label by id.";
        String java = "Return only the body for Entry " + fixture.write() + "(Input input). "
                + "Input has id(), actorId(), amount(). Entry has id(), ownerId(), amount(). Repository exposes "
                + "find(String), assigned(String,String), and save(Entry). Throw IllegalArgumentException on invalid input "
                + "and SecurityException on unauthorized access. " + fixture.rules()
                + " Construct Entry(String id,String ownerId,int amount).";
        String sql = "Return only PostgreSQL DDL for the specified schema. Preserve keys, nullability, timestamps and uniqueness.\n"
                + description;
        units.add(new Unit(fixture.name() + "/react", GenerationCapability.FRONTEND, react, null,
                response -> react(fixture, fixed, response)));
        units.add(new Unit(fixture.name() + "/java", GenerationCapability.BACKEND, java, null,
                response -> java(fixture, response)));
        units.add(new Unit(fixture.name() + "/sql", GenerationCapability.DATABASE, sql, null,
                response -> sql(fixture, response)));
        units.add(new Unit(fixture.name() + "/multi-file", GenerationCapability.CODE_REVIEW,
                "Return one object with reactBody, javaBody and migration. Honor the same route and data contracts.\n"
                        + react + "\n" + java + "\n" + sql,
                Map.of("type", "object", "required", List.of("reactBody", "javaBody", "migration"),
                        "additionalProperties", false, "properties", Map.of(
                                "reactBody", Map.of("type", "string"), "javaBody", Map.of("type", "string"),
                                "migration", Map.of("type", "string"))),
                response -> {
                    var fields = MAPPER.readTree(response);
                    require(fields.isObject() && fields.size() == 3
                            && List.of("reactBody", "javaBody", "migration").stream().allMatch(key -> fields.path(key).isTextual()),
                            "Return exactly the three requested source strings.");
                    react(fixture, fixed, unfence(fields.path("reactBody").asText()));
                    java(fixture, unfence(fields.path("javaBody").asText()));
                    sql(fixture, unfence(fields.path("migration").asText()));
                }));
        return List.copyOf(units);
    }

    private static ContractGenerationPlan.Inventory fixedInventory(Fixture fixture, RequirementsCoverage coverage) {
        var json = MAPPER.createObjectNode().put("frontendOrigin", "http://localhost:5173");
        var routes = json.putArray("routes");
        routes.addObject().put("method", "GET").put("route", fixture.collection()).put("businessOperation", "List records")
                .put("authentication", "Bearer").put("roles", fixture.role()).put("authorization", "Role admission")
                .putArray("requirementIds").add(coverage.ids().getFirst());
        routes.addObject().put("method", fixture.method()).put("route", fixture.mutation()).put("businessOperation", "Update record")
                .put("authentication", "Bearer").put("roles", fixture.role()).put("authorization", fixture.authorization())
                .putArray("requirementIds").add(coverage.ids().getLast());
        return new RouteCoverageRecovery(coverage).accept(ContractGenerationPlan.readInventory(MAPPER, json.toString(),
                "/api", true, coverage));
    }

    private static String contract(Fixture fixture, ContractGenerationPlan.Inventory inventory, Map<String, ObjectNode> data) {
        var json = MAPPER.createObjectNode();
        var endpoints = json.putObject("endpoints");
        data.forEach(endpoints::set);
        json.putArray("tables").addObject().put("table", fixture.table()).put("columns", ROW);
        return ContractGenerationPlan.assemble(MAPPER, inventory, json.toString(), "/api", "http://localhost:8080");
    }

    private static void react(Fixture fixture, ContractGenerationPlan.Inventory fixed, String body) throws Exception {
        require(body.contains("loadRecords(") && body.contains("catch") && body.contains(".label")
                && body.contains("onClick") && body.toLowerCase(java.util.Locale.ROOT).contains("loading"),
                "Preserve loading, error handling, API use and rendered labels.");
        var endpoint = fixed.endpoints().getFirst();
        var list = MAPPER.createObjectNode().put("serviceMethod", fixture.list()).put("requestBodyType", "none")
                .put("returnType", "array").put("requestFields", "").put("responseFields", "id string, label string");
        list.putArray("queryParameters").addObject().put("name", fixture.query()).put("type", "string");
        String contract = contract(fixture, new ContractGenerationPlan.Inventory(fixed.frontendOrigin(), List.of(endpoint)),
                Map.of(endpoint.key(), list));
        var client = new ContractDrivenApiClientGenerator();
        String api = client.generate(contract);
        client.validate(api, contract);
        Path directory = Files.createTempDirectory("solaraith-remote-benchmark-");
        try {
            Files.createSymbolicLink(directory.resolve("node_modules"), requiredPath("SOLARAITH_BENCHMARK_NODE_MODULES"));
            Files.writeString(directory.resolve("tsconfig.json"), DeterministicScaffolds.artifact("frontend/tsconfig.json").orElseThrow());
            Path src = Files.createDirectory(directory.resolve("src"));
            Files.writeString(src.resolve("contract-client.ts"), api);
            Files.writeString(src.resolve("api.ts"), """
                    import { %s } from "./contract-client";
                    export async function loadRecords(token: string): Promise<{id: string; label: string}[]> {
                      const response = await %s({token});
                      return (response ?? []).filter((value): value is {id: string; label: string} =>
                        typeof value === "object" && value !== null && "id" in value && "label" in value
                        && typeof value.id === "string" && typeof value.label === "string");
                    }
                    """.formatted(fixture.list(), fixture.list()));
            Files.writeString(src.resolve("App.tsx"),
                    CompilerGuidedGeneration.react(Map.of("react", List.of("useState"), "./api", List.of("loadRecords")), body));
            CompilerGuidedGeneration.compileTypeScript(requiredPath("SOLARAITH_BENCHMARK_TSC"), directory.resolve("tsconfig.json"));
        } finally {
            delete(directory);
        }
    }

    private static void java(Fixture fixture, String body) {
        String authorization = fixture.name().equals("library") ? "ownerId()" : "repository.assigned(";
        require(body.contains(authorization) && body.contains("input.actorId()") && body.contains("SecurityException")
                && body.contains("IllegalArgumentException") && body.contains("return repository.save(")
                && body.indexOf(authorization) < body.indexOf("repository.save(")
                && (fixture.name().equals("library") ? body.contains("repository.find(") && body.contains("+")
                    : body.contains("-50") && body.contains("125")),
                "Preserve numeric validation, authoritative ownership or assignment checks, and repository save.");
        CompilerGuidedGeneration.compileJava(Map.of(
                "ApplicationService.java", CompilerGuidedGeneration.javaService("ApplicationService", "Repository",
                        "Operations", "Entry", fixture.write(), "Input", body),
                "Repository.java", "package generated.app; interface Repository { Entry find(String id); "
                        + "boolean assigned(String id, String actorId); Entry save(Entry entry); }",
                "Operations.java", "package generated.app; interface Operations { Entry " + fixture.write() + "(Input input); }",
                "Input.java", CompilerGuidedGeneration.javaRecord("Input", Map.of("id", "String", "actorId", "String", "amount", "int")),
                "Entry.java", "package generated.app; public record Entry(String id, String ownerId, int amount) {}"),
                System.getProperty("java.class.path"));
    }

    private static void sql(Fixture fixture, String response) throws Exception {
        Path file = Files.createTempFile("solaraith-benchmark-sql-", ".sql");
        try {
            Files.writeString(file, response);
            var process = new ProcessBuilder("python3", requiredPath("SOLARAITH_BENCHMARK_SQL_VALIDATOR").toString(),
                    fixture.name(), file.toString()).redirectErrorStream(true).start();
            if (!process.waitFor(15, java.util.concurrent.TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new IllegalStateException("Static SQL validator timed out.");
            }
            require(process.exitValue() == 0, "PostgreSQL parse or schema check failed: "
                    + new String(process.getInputStream().readNBytes(800), java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            Files.deleteIfExists(file);
        }
    }

    private static Path requiredPath(String name) {
        String value = System.getenv(name);
        require(value != null && !value.isBlank(), "Set " + name + " for compiler verification.");
        return Path.of(value).toAbsolutePath();
    }

    private static void delete(Path root) throws java.io.IOException {
        try (var paths = Files.walk(root)) {
            for (var path : paths.sorted(Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }

    private static String unfence(String content) {
        String text = content == null ? "" : content.strip();
        if (text.startsWith("```") && text.endsWith("\n```")) {
            int end = text.indexOf('\n');
            if (end >= 0) return text.substring(end + 1, text.length() - 4).strip();
        }
        return text;
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new IllegalArgumentException(message);
    }
}
