package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CompilerGuidedGenerationTest {
    @Test
    void deterministicScaffoldsPassTheOptInProductionValidators() throws Exception {
        var service = new WorkflowArtifactService(null, null, new com.fasterxml.jackson.databind.ObjectMapper(),
                null, new ContractDrivenApiClientGenerator(), true);
        var validate = WorkflowArtifactService.class.getDeclaredMethod(
                "validate", String.class, String.class, String.class, String.class);
        validate.setAccessible(true);
        for (String path : List.of("frontend/package.json", "frontend/index.html", "frontend/src/main.tsx",
                "frontend/tsconfig.json", "backend/pom.xml", DeterministicScaffolds.BOOT)) {
            validate.invoke(service, path, DeterministicScaffolds.artifact(path).orElseThrow(), null, null);
        }
    }

    @Test
    void retriesCompilerErrorAndKeepsTheDeterministicReactInterface() {
        AiService ai = mock(AiService.class);
        when(ai.generateArtifact(anyString(), isNull(), eq("frontend/src/App.tsx"), eq(GenerationCapability.FRONTEND)))
                .thenReturn(generation("return <main>{missing}</main>;"), generation("return <main>Readings</main>;"));
        var attempts = new java.util.ArrayList<CompilerGuidedGeneration.Attempt>();
        String source = CompilerGuidedGeneration.generate(ai, GenerationCapability.FRONTEND, "frontend/src/App.tsx", "Render readings.",
                body -> CompilerGuidedGeneration.react(Map.of("react", List.of("useState")), body),
                assembled -> { if (assembled.contains("missing")) throw new IllegalArgumentException("TS2304: Cannot find name missing"); },
                attempts::add);
        assertTrue(source.contains("export default function App()"));
        assertEquals(2, attempts.size());
        verify(ai).generateArtifact(contains("TS2304"), isNull(), eq("frontend/src/App.tsx"), eq(GenerationCapability.FRONTEND));
    }

    @Test
    void rejectsPlaceholderBodiesWithinTwoAttempts() {
        AiService ai = mock(AiService.class);
        when(ai.generateArtifact(anyString(), isNull(), eq("service"), eq(GenerationCapability.BACKEND)))
                .thenReturn(generation("throw new UnsupportedOperationException();"));
        assertThrows(IllegalStateException.class, () -> CompilerGuidedGeneration.generate(ai, GenerationCapability.BACKEND,
                "service", "Implement a method", body -> fail("placeholder must not assemble"), source -> fail(), attempt -> {}));
        verify(ai, times(2)).generateArtifact(anyString(), isNull(), eq("service"), eq(GenerationCapability.BACKEND));
    }

    @Test
    void compilesJavaServiceAgainstControlledDtosAndInterfaces() {
        String service = CompilerGuidedGeneration.javaService("ApplicationService", "Repository", "Operations",
                "Item", "save", "Input", "return repository.save(new Item(input.label().trim()));");
        CompilerGuidedGeneration.compileJava(Map.of(
                "ApplicationService.java", service,
                "Operations.java", "package generated.app; interface Operations { Item save(Input input); }",
                "Repository.java", "package generated.app; interface Repository { Item save(Item item); }",
                "Item.java", CompilerGuidedGeneration.javaRecord("Item", Map.of("label", "String")),
                "Input.java", CompilerGuidedGeneration.javaRecord("Input", Map.of("label", "String"))),
                System.getProperty("java.class.path"));
    }

    @Test
    void preservesExplicitTimestampAndRelationalConstraints() {
        var key = new PostgresSchemaScaffold.Column("id", PostgresSchemaScaffold.Type.UUID, false);
        var parent = new PostgresSchemaScaffold.Table("parent", List.of(key), List.of("id"), List.of(), List.of());
        var child = new PostgresSchemaScaffold.Table("child", List.of(key,
                new PostgresSchemaScaffold.Column("parent_id", PostgresSchemaScaffold.Type.UUID, false),
                new PostgresSchemaScaffold.Column("observed_at", PostgresSchemaScaffold.Type.TIMESTAMP_WITH_TIME_ZONE, false)),
                List.of("id"), List.of(List.of("parent_id", "observed_at")),
                List.of(new PostgresSchemaScaffold.ForeignKey(List.of("parent_id"), "parent", List.of("id"))));
        String sql = PostgresSchemaScaffold.render(List.of(child, parent));
        assertTrue(sql.contains("\"observed_at\" timestamptz NOT NULL"));
        assertTrue(sql.contains("UNIQUE (\"parent_id\", \"observed_at\")"));
        assertTrue(sql.contains("FOREIGN KEY (\"parent_id\") REFERENCES \"parent\" (\"id\")"));
        assertThrows(IllegalArgumentException.class, () -> PostgresSchemaScaffold.render(List.of(child)));
    }

    private AiService.ArtifactResult generation(String content) {
        return new AiService.ArtifactResult(content, "fixture", 1, 1, "stop", 1);
    }
}
