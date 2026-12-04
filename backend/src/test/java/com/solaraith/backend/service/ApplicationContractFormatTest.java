package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.tools.ToolProvider;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ApplicationContractFormatTest {
    private static final String LIBRARY = """
            {"frontendOrigin":"http://localhost:5173","routes":[
              {"method":"GET","route":"/api/books/{isbn}/","authentication":"none","roles":"",
               "authorization":"Public catalogue","requestFields":"","responseFields":"isbn, title",
               "operationId":"readBook","serviceMethod":"readBook",
               "pathParameterTypes":[],
               "queryParameters":[{"name":"language","type":"string"}],
               "requestBodyType":"none","returnType":"object"}
            ],"tables":[{"table":"books","columns":"isbn text, title text"}]}
            """;
    private static final String SENSOR = """
            {"frontendOrigin":"https://console.example.test","routes":[
              {"method":"POST","route":"/edge/v2/sensors/{id}/readings","authentication":"Bearer",
               "roles":"OPERATOR","authorization":"Operator must own the sensor",
               "requestFields":"temperature number","responseFields":"",
               "operationId":"recordReading","serviceMethod":"storeReading",
               "pathParameterTypes":[{"name":"id","type":"uuid"}],"queryParameters":[],
               "requestBodyType":"object","returnType":"none"}
            ],"tables":[{"table":"readings","columns":"sensor_id uuid, temperature numeric"}]}
            """;

    private final ObjectMapper mapper = new ObjectMapper();
    private final ContractDrivenApiClientGenerator clients = new ContractDrivenApiClientGenerator();

    @Test
    void normalizesSinglePrefixAndPreservesTrailingSlashAndQuerySignature() {
        String contract = render(LIBRARY, "/api");
        assertTrue(contract.contains("| GET | /books/{isbn}/ |"), contract);
        assertTrue(contract.contains("readBook(String isbn, String language);"), contract);
        assertTrue(contract.contains("readBook(isbn: string, options: Omit<ApiRequestOptions"));
        String client = clients.generate(contract);
        clients.validate(client, contract);
        assertTrue(client.contains("url.searchParams.set(name, String(value))"));
        assertTrue(client.contains("}/\u0060"));
        assertFalse(client.contains("/api/api/"));
    }

    @Test
    void rendersNestedBasePathAndTypedSignaturesForAnUnrelatedApplication(@TempDir Path output) throws Exception {
        String contract = render(SENSOR, "/edge/v2");
        assertTrue(contract.contains("| POST | /sensors/{id}/readings |"));
        assertTrue(contract.contains("Operator must own the sensor"));
        String declaration = "void storeReading(java.util.UUID id, java.util.Map<String, Object> body);";
        assertTrue(contract.contains(declaration));
        Path java = Files.writeString(output.resolve("ReadingService.java"), "interface ReadingService {" + declaration + "}");
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, "-d", output.toString(), java.toString()));
        clients.validateArchitectureConsistency("API base path: /edge/v2\nBackend origin: http://localhost:8080", contract);
        String client = clients.generate(contract);
        clients.validate(client, contract);
        assertTrue(client.contains("recordReading(id: string, body: Record<string, unknown>, options: ApiRequestOptions)"));
        assertTrue(client.contains("apiRequest<undefined>"));
    }

    @Test
    void rejectsDuplicatedOrAmbiguousPrefixesAndNormalizedRouteCollisions() throws Exception {
        assertTrue(failure(LIBRARY.replace("/api/books", "/api/api/books"), "/api").contains("ambiguous base path"));
        assertTrue(failure(LIBRARY.replace("/api/books/{isbn}/", "/api"), "/api").contains("ambiguous base path"));
        var data = (com.fasterxml.jackson.databind.node.ObjectNode) mapper.readTree(LIBRARY);
        var routes = (com.fasterxml.jackson.databind.node.ArrayNode) data.path("routes");
        var other = (com.fasterxml.jackson.databind.node.ObjectNode) routes.get(0).deepCopy();
        other.put("route", "/books/{isbn}/");
        other.put("operationId", "lookupBook");
        other.put("serviceMethod", "lookupBook");
        routes.add(other);
        assertTrue(failure(data.toString(), "/api").contains("collides with another endpoint"));
    }

    @Test
    void rejectsInvalidPathsAndParameterMetadataWithSpecificFeedback() {
        assertTrue(failure(LIBRARY.replace("/api/books", "/api/../books"), "/api").contains("dot segments"));
        String badParameter = LIBRARY.replace("\"name\":\"language\"", "\"name\":\"some-name\"");
        assertTrue(failure(badParameter, "/api").contains("valid Java identifier"));
        assertTrue(failure(SENSOR.replace("{id}", "{sensorId}"), "/edge/v2").contains("does not match a placeholder"));
        assertTrue(failure(SENSOR.replace("recordReading", "await"), "/edge/v2").contains("invalid operationId"));
    }

    @Test
    void derivesMultiplePathParametersInRouteOrderAndSortsQueryParameters() {
        String json = LIBRARY.replace("/books/{isbn}/", "/organizations/{organizationId}/books/{isbn}")
                .replace("\"pathParameterTypes\":[]", "\"pathParameterTypes\":[{\"name\":\"isbn\",\"type\":\"integer\"}]")
                .replace("{\"name\":\"language\",\"type\":\"string\"}", "{\"name\":\"language\",\"type\":\"string\"},{\"name\":\"edition\",\"type\":\"integer\"}");
        String contract = render(json, "/api");
        assertTrue(contract.contains("readBook(String organizationId, Long isbn, Long edition, String language)"));
        String client = clients.generate(contract);
        assertTrue(client.contains("readBook(organizationId: string, isbn: number"));
        assertTrue(client.contains("encodeURIComponent(String(organizationId))"));
        assertTrue(client.contains("encodeURIComponent(String(isbn))"));
        assertTrue(client.contains("options, [\"edition\", \"language\"]"));
        assertTrue(client.contains("edition?: number; language?: string"));
    }

    @Test
    void validatesQueryOnlyRoutesAndRejectsCollisionsWithParameterSpecificDiagnostics() {
        String collection = LIBRARY.replace("/books/{isbn}/", "/books");
        assertTrue(render(collection, "/api").contains("readBook(String language)"));
        assertTrue(failure(collection.replace("/books", "/books?page=1"), "/api").contains("without dot segments"));
        assertTrue(failure(LIBRARY.replace("{isbn}", "{isbn"), "/api").contains("absolute-path route"));
        String query = "{\"name\":\"language\",\"type\":\"string\"}";
        String duplicate = failure(LIBRARY.replace(query, query + "," + query), "/api");
        assertTrue(duplicate.contains("GET /books/{isbn}/"));
        assertTrue(duplicate.contains("queryParameters parameter language (path placeholders: isbn) is duplicated"));
        String collision = failure(LIBRARY.replace("language", "isbn"), "/api");
        assertTrue(collision.contains("GET /books/{isbn}/"));
        assertTrue(collision.contains("queryParameters parameter isbn (path placeholders: isbn) conflicts"));
    }

    private String render(String json, String basePath) {
        return ApplicationContractFormat.render(mapper, json, basePath, "http://localhost:8080");
    }

    private String failure(String json, String basePath) {
        return assertThrows(IllegalArgumentException.class, () -> render(json, basePath)).getMessage();
    }
}
