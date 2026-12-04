package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Map;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

class ContractGenerationPlanTest {
    static final String INVENTORY = """
            {"frontendOrigin":"http://localhost:5173","routes":[
              {"method":"GET","route":"/api/events","operationId":"getEvents",
               "businessOperation":"List events","authentication":"none","roles":"","authorization":""},
              {"method":"GET","route":"/events/{id}","operationId":"getEvent",
               "businessOperation":"Find event","authentication":"Bearer","roles":"Organizer",
               "authorization":"Organizer owns the event"}
            ]}
            """;
    static final String METADATA = """
            {"endpoints":{
              "endpoint1":{"serviceMethod":"findEvents","queryParameters":[{"name":"page","type":"integer"}],
                           "requestBodyType":"none","returnType":"array","requestFields":"","responseFields":"id, name"},
              "endpoint2":{"serviceMethod":"findEvent","pathTypes":{"id":"default"},"queryParameters":[],
                           "requestBodyType":"none","returnType":"object","requestFields":"","responseFields":"id, name"}
            },"tables":[{"table":"events","columns":"id bigint, name text"}]}
            """;
    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void methodSpecificSchemaDerivesKnownMetadataAndRejectsGetBodyFields() {
        String source = "GET /events (operation getEvents): optional integer query page; response array.\n"
                + "GET /groups/{group}/events/{id} (operation getEvent): UUID id; response object.";
        var coverage = RequirementsCoverage.explicit(source, "/api");
        String json = INVENTORY.replace("/events/{id}", "/groups/{group}/events/{id}")
                .replace("\"getEvents\",", "\"getEvents\",\"requirementIds\":[\"" + coverage.ids().getFirst() + "\"],")
                .replace("\"getEvent\",", "\"getEvent\",\"requirementIds\":[\"" + coverage.ids().getLast() + "\"],");
        var inventory = ContractGenerationPlan.readInventory(mapper, json, "/api", true);
        var first = new ContractGenerationPlan.EndpointUnit(inventory.endpoints().getFirst(), coverage);
        var second = new ContractGenerationPlan.EndpointUnit(inventory.endpoints().getLast(), coverage);
        var properties = mapper.valueToTree(first.schema()).path("properties");
        for (String excluded : java.util.List.of("requestBodyType", "requestFields", "queryParameters", "pathTypes", "returnType")) {
            assertFalse(properties.has(excluded), excluded);
        }
        var overrides = mapper.valueToTree(second.schema()).path("properties").path("pathTypes").path("properties");
        assertTrue(overrides.has("group"));
        assertFalse(overrides.has("id"));
        var data = first.read(mapper, "{\"responseFields\":\"id, name\"}");
        assertEquals("none", data.path("requestBodyType").asText());
        assertEquals("page", data.path("queryParameters").get(0).path("name").asText());
        assertThrows(IllegalArgumentException.class,
                () -> first.read(mapper, "{\"responseFields\":\"id\",\"requestBodyType\":\"object\"}"));
    }

    @Test
    void capsTotalGenerationCallsIndependentOfProviderBehavior() {
        var budget = new ContractGenerationBudget();
        for (int call = 0; call < ContractGenerationBudget.MAX_CALLS; call++) {
            assertEquals("result", budget.call(() -> "result"));
        }
        assertThrows(ContractGenerationBudget.Exhausted.class,
                () -> budget.call(() -> fail("Budget must reject before calling the provider")));
    }

    @Test
    void assemblesOneAuthoritativeContractAndPreservesQueries() {
        var inventory = inventory(INVENTORY);
        String contract = assemble(inventory, METADATA);
        assertEquals(contract, assemble(inventory, METADATA));
        var generator = new ContractDrivenApiClientGenerator();
        var parsed = generator.parse(contract);
        assertTrue(parsed.operations().stream().anyMatch(op -> op.route().equals("/events")
                && op.queryTypes().equals(Map.of("page", "integer"))));
        assertTrue(parsed.operations().stream().anyMatch(op -> op.route().equals("/events/{id}")
                && op.pathTypes().equals(Map.of("id", "string"))));
        String client = generator.generate(contract);
        generator.validate(client, contract);
        assertTrue(client.contains("options, [\"page\"]"));
        assertTrue(contract.contains("Organizer owns the event"));
    }

    @Test
    void rejectsCrossEndpointPathMetadataRouteRedefinitionAndQueryConflicts() {
        var inventory = inventory(INVENTORY);
        assertTrue(assertThrows(IllegalArgumentException.class, () -> assemble(inventory,
                METADATA.replace("\"endpoint1\":{", "\"endpoint1\":{\"pathTypes\":{\"id\":\"string\"},")))
                .getMessage().contains("endpoint1 GET /events contains unexpected fields"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> assemble(inventory,
                METADATA.replace("\"id\":\"default\"", "\"other\":\"default\"")))
                .getMessage().contains("endpoint2 GET /events/{id} pathTypes is missing fields [id]"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> assemble(inventory,
                METADATA.replace("\"queryParameters\":[]", "\"queryParameters\":[{\"name\":\"id\",\"type\":\"string\"}]")))
                .getMessage().contains("conflicts with a path placeholder"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> assemble(inventory,
                METADATA.replace("\"endpoint2\":{", "\"endpoint2\":{\"route\":\"/other\",")))
                .getMessage().contains("unexpected fields"));
    }

    @Test
    void rejectsIncompleteAndAmbiguousInventoryBeforeMetadataGeneration() {
        assertThrows(IllegalArgumentException.class, () -> inventory("{}"));
        assertThrows(IllegalArgumentException.class, () -> inventory(INVENTORY.replace("/events/{id}", "/events")));
        assertThrows(IllegalArgumentException.class, () -> inventory(INVENTORY.replace("/events/{id}", "/events/{id")));
        assertThrows(IllegalArgumentException.class, () -> inventory(INVENTORY.replace("\"getEvent\"", "\"await\"")));
    }

    private ContractGenerationPlan.Inventory inventory(String text) {
        return ContractGenerationPlan.readInventory(mapper, text, "/api");
    }

    private String assemble(ContractGenerationPlan.Inventory inventory, String text) {
        return ContractGenerationPlan.assemble(mapper, inventory, text, "/api", "http://localhost:8080");
    }
}
