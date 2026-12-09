package com.solaraith.backend.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.UUID;
import com.solaraith.backend.entity.GeneratedFile;
import com.solaraith.backend.entity.Project;
import com.solaraith.backend.exception.ResourceNotFoundException;
import com.solaraith.backend.repository.GeneratedFileRepository;
import java.util.Map;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.entity.TaskStage;
import com.solaraith.backend.entity.WorkflowMode;
import com.solaraith.backend.entity.WorkflowRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import com.solaraith.backend.entity.WorkflowTask;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.Mockito.*;

import static org.junit.jupiter.api.Assertions.*;

class FrontendWebsiteTest {
    private final ObjectMapper mapper = new ObjectMapper();
    private static final String APP = """
            import { useState } from 'react';
            export default function App() {
              const [active, setActive] = useState(false);
              return <main className="catalog"><h1>Catalog</h1>
                <button onClick={() => setActive(!active)}>{active ? 'Hide' : 'Browse'}</button>
                {active && <p>Available books</p>}</main>;
            }
            """;
    private static final String CSS = ".catalog { padding: 1rem; }";

    private AiService.ArtifactResult result(String source) throws Exception {
        return new AiService.ArtifactResult(mapper.writeValueAsString(Map.of("source", source)),
                "fixture", 120, 130, "stop", 14L);
    }

    @Test
    void preservesLegacyModeAndUsesASeparateEightStageWebsiteManifest() throws Exception {
        assertEquals(WorkflowMode.FULL_STACK, new WorkflowRun().getMode());
        assertEquals(WorkflowMode.FRONTEND_FIRST, new WorkflowRun(null, WorkflowMode.FRONTEND_FIRST).getMode());
        var unique = new HashSet<String>();
        for (var stage : TaskStage.values()) {
            assertFalse(FrontendWebsite.paths(stage).isEmpty());
            assertTrue(FrontendWebsite.paths(stage).stream().allMatch(unique::add));
        }
        var files = FrontendWebsite.scaffolds();
        assertEquals(new HashSet<>(FrontendWebsite.SCAFFOLDS), files.keySet());
        assertTrue(files.get("frontend/src/main.tsx").contains("createRoot(root).render(<App />)"));
        assertTrue(FrontendWebsite.report(TaskStage.BACKEND, "").contains("deferred"));
        assertTrue(FrontendWebsite.report(TaskStage.DATABASE, "").contains("PostgreSQL and migrations are deferred"));
        assertTrue(FrontendWebsite.report(TaskStage.TESTING, "").contains("separate restricted preview"));
    }

    @Test
    void websitePromptRequestsCompactProjectSpecificCodeWithoutDroppingInteractions() {
        String requirements = "Build a music library with search, playlists, and local persistence.";
        String prompt = FrontendWebsite.appPrompt(requirements);
        assertTrue(prompt.contains("Generate only App.tsx"));
        assertTrue(prompt.contains("fewer than 4500 completion tokens"));
        assertTrue(prompt.contains("Implement every requested interaction"));
        assertTrue(prompt.endsWith(requirements + "\n"));
        assertFalse(prompt.contains("EventFlow"));
        String style = FrontendWebsite.stylePrompt(requirements, APP);
        assertTrue(style.contains("Generate only styles.css"));
        assertTrue(style.contains("literal class names: catalog"));
        assertFalse(style.contains(APP));
    }

    @Test
    void singleRequestPolicyPreservesTruncationAndNeverAttemptsRepair(@TempDir Path temp) {
        String tooling=System.getProperty("solaraith.test.website-tooling","");
        assumeTrue(!tooling.isBlank(),"Requires trusted tool inventory.");
        var task=new WorkflowTask(new WorkflowRun(null,WorkflowMode.STUDIO),TaskStage.FRONTEND);
        var ai=mock(AiService.class);
        when(ai.generateArtifact(anyString(),eq(FrontendWebsite.SCHEMA),eq(FrontendWebsite.APP),eq(GenerationCapability.WEBSITE)))
                .thenReturn(new AiService.ArtifactResult("{","fixture",100,6000,"length",1L));
        var service=new WorkflowArtifactService(ai,null,mapper,mock(WorkflowArtifactCheckpoint.class),null);
        org.springframework.test.util.ReflectionTestUtils.setField(service,"websiteMaxAttempts",1);
        var failure=assertThrows(IllegalStateException.class,()->service.generateWebsiteBundle(task,"Book tracker",Path.of(tooling),temp.resolve("dist")));
        assertTrue(failure.getMessage().contains("TRUNCATED"));
        verify(ai,times(1)).generateArtifact(anyString(),any(),anyString(),eq(GenerationCapability.WEBSITE));
        assertFalse(Files.exists(temp.resolve("dist")));
    }

    @Test
    void productionBundleRepairsTruncationThenCompilesWithTrustedTools(@TempDir Path temp) throws Exception {
        String tooling = System.getProperty("solaraith.test.website-tooling", "");
        assumeTrue(!tooling.isBlank(), "Set solaraith.test.website-tooling to run the isolated compiler integration test.");
        var task = new WorkflowTask(new WorkflowRun(null, WorkflowMode.FRONTEND_FIRST), TaskStage.FRONTEND);
        var ai = mock(AiService.class);
        var checkpoints = mock(WorkflowArtifactCheckpoint.class);
        when(ai.generateArtifact(anyString(), eq(FrontendWebsite.SCHEMA), eq(FrontendWebsite.APP), eq(GenerationCapability.WEBSITE)))
                .thenReturn(new AiService.ArtifactResult("{", "fixture", 385, 6000, "length", 18971L), result(APP));
        when(ai.generateArtifact(contains("literal class names: catalog"), eq(FrontendWebsite.SCHEMA),
                eq(FrontendWebsite.STYLE), eq(GenerationCapability.WEBSITE))).thenReturn(result(CSS));
        var service = new WorkflowArtifactService(ai, null, mapper, checkpoints, null);
        Path preview = temp.resolve("dist");
        var bundle = service.generateWebsiteBundle(task, "Display a toggleable library catalog.", Path.of(tooling), preview);
        assertEquals(6, bundle.size());
        assertEquals(APP, bundle.get(FrontendWebsite.APP));
        assertEquals(CSS, bundle.get(FrontendWebsite.STYLE));
        assertTrue(Files.isRegularFile(preview.resolve("index.html")));
        try (var assets = Files.list(preview.resolve("assets"))) {
            assertTrue(assets.anyMatch(path -> path.toString().endsWith(".js")));
        }
        var prompts = org.mockito.ArgumentCaptor.forClass(String.class);
        verify(ai, times(2)).generateArtifact(prompts.capture(), eq(FrontendWebsite.SCHEMA),
                eq(FrontendWebsite.APP), eq(GenerationCapability.WEBSITE));
        assertTrue(prompts.getAllValues().stream().allMatch(prompt -> prompt.contains("toggleable library catalog")));
        assertTrue(prompts.getValue().contains("requested file as one complete source string"));
        assertTrue(prompts.getValue().contains("retaining all required behavior"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void cssFailureLeavesValidatedAppCheckpointAndRecoverySkipsItsGeneration(boolean local) throws Exception {
        String tooling = System.getProperty("solaraith.test.website-tooling", "");
        assumeTrue(!tooling.isBlank(), "Requires isolated website compiler tooling.");
        var project = new Project();
        project.setId(UUID.randomUUID());
        project.setDescription("Build a catalog.");
        var workflow = new WorkflowRun(project, WorkflowMode.FRONTEND_FIRST);
        workflow.setId(UUID.randomUUID());
        var task = new WorkflowTask(workflow, TaskStage.FRONTEND);
        var repository = mock(GeneratedFileRepository.class);
        var checkpoints = mock(WorkflowArtifactCheckpoint.class);
        var stored = new ArrayList<GeneratedFile>();
        stored.add(new GeneratedFile(project, "docs/website-requirements.md", "md", "Build a catalog.", 1));
        stored.add(new GeneratedFile(project, "docs/website-architecture.md", "md", "Use browser-local state.", 1));
        when(repository.findByWorkflowRunId(workflow.getId())).thenReturn(stored);

        org.mockito.stubbing.Answer<Void> save = call -> {
            var file = new GeneratedFile(project, call.getArgument(2), "source", call.getArgument(3), 1);
            file.setWorkflowRun(workflow);
            file.setDependencyFingerprint(call.getArgument(call.getArguments().length - 1));
            stored.add(file);
            return null;
        };
        doAnswer(save).when(checkpoints).save(eq(workflow.getId()), eq(TaskStage.FRONTEND), anyString(), anyString(),
                eq(GeneratedFile.GenerationSource.DETERMINISTIC), anyString());
        doAnswer(save).when(checkpoints).save(eq(workflow.getId()), eq(TaskStage.FRONTEND), anyString(), anyString(), anyString());

        var ai = mock(AiService.class);
        when(ai.generateArtifact(anyString(), eq(FrontendWebsite.SCHEMA), eq(FrontendWebsite.APP),
                eq(GenerationCapability.WEBSITE))).thenReturn(result(APP));
        when(ai.generateArtifact(contains("literal class names: catalog"), eq(FrontendWebsite.SCHEMA),
                eq(FrontendWebsite.STYLE), eq(GenerationCapability.WEBSITE)))
                .thenReturn(result(".unrelated { color: red; }"));
        var first = new WorkflowArtifactService(ai, repository, mapper, checkpoints, null);
        org.springframework.test.util.ReflectionTestUtils.setField(first, "websiteToolingRoot", tooling);
        assertThrows(IllegalStateException.class, () -> first.generateWebsite(task));
        var app = stored.stream().filter(file -> file.getPath().equals(FrontendWebsite.APP)).findFirst().orElseThrow();
        assertEquals(APP, app.getContent());
        assertNotNull(app.getDependencyFingerprint());
        assertFalse(stored.stream().anyMatch(file -> file.getPath().equals(FrontendWebsite.STYLE)));
        verify(ai, times(2)).generateArtifact(anyString(), eq(FrontendWebsite.SCHEMA), eq(FrontendWebsite.STYLE),
                eq(GenerationCapability.WEBSITE));

        var recoveryAi = mock(AiService.class);
        if (!local) {
            when(recoveryAi.generateArtifact(contains("literal class names: catalog"), eq(FrontendWebsite.SCHEMA),
                    eq(FrontendWebsite.STYLE), eq(GenerationCapability.WEBSITE))).thenReturn(result(CSS));
        }
        var recovery = new WorkflowArtifactService(recoveryAi, repository, mapper, checkpoints, null);
        org.springframework.test.util.ReflectionTestUtils.setField(recovery, "websiteToolingRoot", tooling);
        org.springframework.test.util.ReflectionTestUtils.setField(recovery, "deterministicWebsiteStyling", local);
        recovery.generateWebsite(task);
        if (local) verifyNoInteractions(recoveryAi);
        verify(recoveryAi, never()).generateArtifact(anyString(), anyMap(), eq(FrontendWebsite.APP), eq(GenerationCapability.WEBSITE));
        var style = stored.stream().filter(file -> file.getPath().equals(FrontendWebsite.STYLE)).findFirst().orElseThrow();
        assertEquals(1, app.getVersion());
        assertEquals(local ? LocalWebsiteStyles.render(APP, project.getDescription()) : CSS, style.getContent());
        assertNotNull(style.getDependencyFingerprint());

        task.setStatus(com.solaraith.backend.entity.TaskStatus.COMPLETED);
        assertTrue(recovery.invalidCompletedStage(workflow.getId(), java.util.List.of(task)).isEmpty());
        app.setContent(APP.replace("Catalog</h1>", "Updated catalog</h1>"));
        assertEquals(java.util.Optional.of(TaskStage.FRONTEND),
                recovery.invalidCompletedStage(workflow.getId(), java.util.List.of(task)));
    }

    @Test
    void testingPersistsScopedBundleThatSurvivesServiceReconstructionAndRejectsInvalidBuilds() throws Exception {
        String tooling = System.getProperty("solaraith.test.website-tooling", "");
        assumeTrue(!tooling.isBlank(), "Requires isolated website compiler tooling.");
        var project = new Project();
        project.setId(UUID.randomUUID());
        project.setDescription("Build a catalog.");
        var run = new WorkflowRun(project, WorkflowMode.FRONTEND_FIRST);
        run.setId(UUID.randomUUID());
        var task = new WorkflowTask(run, TaskStage.TESTING);
        var repository = mock(GeneratedFileRepository.class);
        var checkpoints = mock(WorkflowArtifactCheckpoint.class);
        var sources = FrontendWebsite.scaffolds();
        sources.put(FrontendWebsite.APP, APP);
        sources.put(FrontendWebsite.STYLE, CSS);
        var rows = new ArrayList<GeneratedFile>();
        sources.forEach((path, content) -> {
            var file = new GeneratedFile(project, path, "source", content, 1);
            file.setWorkflowRun(run);
            rows.add(file);
        });
        rows.add(new GeneratedFile(project, "docs/website-requirements.md", "md", "# Website requirements", 1));
        when(repository.findByWorkflowRunId(run.getId())).thenReturn(rows);
        when(repository.findByProjectIdAndWorkflowRunId(project.getId(), run.getId())).thenReturn(rows);
        doAnswer(call -> {
            var file = new GeneratedFile(project, call.getArgument(2), "json", call.getArgument(3), 1);
            file.setWorkflowRun(run);
            file.setGenerationSource(call.getArgument(4));
            file.setDependencyFingerprint(call.getArgument(5));
            rows.add(file);
            return null;
        }).when(checkpoints).save(eq(run.getId()), eq(TaskStage.TESTING), eq(WebsitePreview.PATH), anyString(),
                eq(GeneratedFile.GenerationSource.DETERMINISTIC), anyString());
        var builder = new WorkflowArtifactService(null, repository, mapper, checkpoints, null);
        org.springframework.test.util.ReflectionTestUtils.setField(builder, "websiteToolingRoot", tooling);
        var app = rows.stream().filter(file -> file.getPath().equals(FrontendWebsite.APP)).findFirst().orElseThrow();
        String validApp = app.getContent();
        app.setContent("export default function App() { return <main className=\"catalog\">{missingCatalog}</main>; }");
        assertThrows(IllegalArgumentException.class, () -> builder.generateWebsite(task));
        verifyNoInteractions(checkpoints);

        app.setContent(validApp);
        builder.generateWebsite(task);
        verify(checkpoints).save(eq(run.getId()), eq(TaskStage.TESTING), eq(WebsitePreview.PATH), anyString(),
                eq(GeneratedFile.GenerationSource.DETERMINISTIC), anyString());
        var reader = new WorkflowArtifactService(null, repository, mapper, checkpoints, null);
        assertFalse(reader.websitePreview(project.getId(), run.getId()).script().isBlank());
        assertFalse(reader.list(run.getId()).stream().anyMatch(file -> file.path().equals(WebsitePreview.PATH)));
        assertThrows(ResourceNotFoundException.class, () -> reader.websitePreview(UUID.randomUUID(), run.getId()));
        app.setContent(validApp.replace("Catalog", "Updated"));
        assertThrows(ResourceNotFoundException.class, () -> reader.websitePreview(project.getId(), run.getId()));
    }

    @Test
    void localStylesAreDeterministicCompatibleAndFollowThemeAndResponsiveClasses() {
        String source = APP.replace("catalog", "catalog grid md:grid-cols-2 lg:grid-cols-3");
        String local = LocalWebsiteStyles.render(source, "Use a dark theme.");
        assertEquals(local, LocalWebsiteStyles.render(source, "Use a dark theme."));
        assertNotEquals(local, LocalWebsiteStyles.render(source, "Use a light theme."));
        assertDoesNotThrow(() -> FrontendWebsite.checkStyle(source, local));
        assertTrue(local.contains(":focus-visible"));
        assertTrue(local.indexOf("[class~=\"md:grid-cols-2\"]") < local.indexOf("[class~=\"lg:grid-cols-3\"]"));
    }

    @Test
    void rejectsInvalidSourceEnvelopeAndIncompatibleStyles() {
        assertThrows(IllegalArgumentException.class, () -> FrontendWebsite.readSource(mapper, "{\"app\":\"a\"}"));
        assertThrows(IllegalArgumentException.class, () -> FrontendWebsite.readSource(mapper,
                "{\"source\":\"a\",\"css\":\"b\"}"));
        assertThrows(IllegalArgumentException.class, () -> FrontendWebsite.readSource(mapper,
                "{\"source\":\"a\",\"source\":\"b\"}"));
        assertThrows(IllegalArgumentException.class, () -> FrontendWebsite.checkApp("fetch('/api')"));
        assertThrows(IllegalArgumentException.class, () -> FrontendWebsite.checkStyle(APP, ".catalog { background: url(x); }"));
        assertThrows(IllegalArgumentException.class, () -> FrontendWebsite.checkStyle(APP, "/* .catalog {} */ .foreign { color: red; }"));
        assertDoesNotThrow(() -> FrontendWebsite.checkStyle(APP, "@media (max-width: 700px) { .catalog { color: red; } }"));
    }
}
