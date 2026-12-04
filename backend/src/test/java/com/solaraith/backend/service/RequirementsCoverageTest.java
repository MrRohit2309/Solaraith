package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

class RequirementsCoverageTest {
    private static final String SOURCE = """
            GET /resources (operation listResources): optional integer query page.
            POST /resources/{id} (operation updateResource): Bearer, only for their own resources.
            """;
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void preservesExplicitOperationsAndValidatesMethodRouteQueryAuthAndOwnership() {
        var coverage = RequirementsCoverage.explicit(SOURCE, "/api");
        var ids = coverage.ids();
        assertEquals(ids, RequirementsCoverage.explicit(SOURCE, "/api").ids());
        var schema = mapper.valueToTree(ContractGenerationPlan.coverageSchema(coverage, ids));
        var allowed = schema.path("properties").path("routes").path("items").path("properties");
        assertEquals(mapper.valueToTree(List.of("/resources", "/resources/{id}")), allowed.path("route").path("enum"));
        var wrong = inventory(endpoint("PUT", "/resources/{page}", "listResources", ids.getFirst()));
        var problems = coverage.endpointProblems(wrong.endpoints().getFirst());
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("must use GET")));
        assertTrue(problems.stream().anyMatch(problem -> problem.contains("query parameters do not belong in the path")));
        var missingProtection = inventory(endpoint("POST", "/resources/{id}", "updateResource", ids.getLast()));
        assertEquals(2, coverage.endpointProblems(missingProtection.endpoints().getFirst()).size());
        var listing = inventory(endpoint("GET", "/resources", "listResources", ids.getFirst()));
        String key = listing.endpoints().getFirst().key();
        var payload = mapper.valueToTree(Map.of("endpoints", Map.of(key, Map.of("queryParameters", List.of()))));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> coverage.validateMetadata(listing, payload))
                .getMessage().contains("query parameter page of type integer"));
    }

    @Test
    void restoresSourceOperationIdsWithoutAskingTheProviderToGenerateThem() {
        var coverage = RequirementsCoverage.explicit(SOURCE, "/api");
        var schema = mapper.valueToTree(ContractGenerationPlan.coverageSchema(coverage, coverage.ids()));
        assertFalse(schema.path("properties").path("routes").path("items").path("properties").has("operationId"));
        var root = mapper.createObjectNode().put("frontendOrigin", "http://localhost:5173");
        var routes = root.putArray("routes");
        var listing = endpoint("GET", "/resources", "unused", coverage.ids().getFirst());
        listing.remove("operationId");
        routes.add(listing);
        routes.add(endpoint("POST", "/resources/{id}", "providerGuess", coverage.ids().getLast())
                .put("authentication", "Bearer").put("authorization", "Caller owns the resource."));
        var accepted = new RouteCoverageRecovery(coverage).accept(
                ContractGenerationPlan.readInventory(mapper, root.toString(), "/api", true, coverage));
        assertEquals(List.of("listResources", "updateResource"),
                accepted.endpoints().stream().map(value -> value.definition().path("operationId").asText()).toList());
    }

    @Test
    void targetedRecoveryPreservesAcceptedEndpointsAndMergesMissingRequirements() {
        var coverage = RequirementsCoverage.explicit(SOURCE, "/api");
        var recovery = new RouteCoverageRecovery(coverage);
        ObjectNode listing = endpoint("GET", "/resources", "listResources", coverage.ids().getFirst());
        var rejected = assertThrows(IllegalArgumentException.class, () -> recovery.accept(inventory(listing)));
        assertTrue(rejected.getMessage().contains("Uncovered mandatory requirements"));
        assertEquals(List.of(coverage.ids().getLast()), recovery.pending());
        ObjectNode update = endpoint("POST", "/resources/{id}", "updateResource", coverage.ids().getLast());
        update.put("authentication", "Bearer").put("authorization", "Caller owns the resource.");
        var merged = recovery.accept(inventory(update));
        assertEquals(List.of("endpoint1", "endpoint2"), merged.endpoints().stream().map(ContractGenerationPlan.Endpoint::key).toList());
        assertEquals(listing, merged.endpoints().getFirst().definition());
        assertEquals(update, merged.endpoints().getLast().definition());
    }

    @Test
    void allowsManyToManySourceBackedMappingsAndRejectsUnfoundedClaims() {
        String source = "List equipment. Retrieve equipment. Update inventory.";
        var coverage = RequirementsCoverage.extracted(mapper, source,
                "{\"operations\":[\"List equipment.\",\"Retrieve equipment.\"]}");
        var ids = coverage.ids();
        var shared = endpoint("GET", "/equipment", "listEquipment", ids.getFirst(), ids.getLast());
        var detail = endpoint("GET", "/equipment/{id}", "getEquipment", ids.getLast());
        assertEquals(2, new RouteCoverageRecovery(coverage).accept(inventory(shared, detail)).endpoints().size());
        assertTrue(coverage.endpointProblems(inventory(endpoint("GET", "/extra", "getExtra", "unknown"))
                .endpoints().getFirst()).getFirst().contains("unknown"));
        assertThrows(IllegalArgumentException.class,
                () -> RequirementsCoverage.extracted(mapper, source, "{\"operations\":[\"Send email.\"]}"));
    }

    private ObjectNode endpoint(String method, String path, String operation, String... ids) {
        var json = mapper.createObjectNode().put("method", method).put("route", path).put("operationId", operation)
                .put("businessOperation", "Manage resources").put("authentication", "none").put("roles", "").put("authorization", "");
        var references = json.putArray("requirementIds");
        for (String id : ids) references.add(id);
        return json;
    }

    private ContractGenerationPlan.Inventory inventory(ObjectNode... operations) {
        var root = mapper.createObjectNode().put("frontendOrigin", "http://localhost:5173");
        var routes = root.putArray("routes");
        for (ObjectNode operation : operations) routes.add(operation);
        return ContractGenerationPlan.readInventory(mapper, root.toString(), "/api", true);
    }
}
