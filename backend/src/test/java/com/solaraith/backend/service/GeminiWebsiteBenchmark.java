package com.solaraith.backend.service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.solaraith.backend.entity.TaskStage;
import com.solaraith.backend.entity.WorkflowRun;
import com.solaraith.backend.entity.WorkflowTask;
import org.springframework.mock.env.MockEnvironment;

import static org.mockito.Mockito.mock;

public final class GeminiWebsiteBenchmark {
    private static final int CONTEXT = 8192;
    private static final int TOKEN_CAP = 2 * (2 * CONTEXT + FrontendWebsite.APP_OUTPUT + FrontendWebsite.STYLE_OUTPUT);
    private static final String REQUIREMENTS = """
            Build a modern responsive Event Management website with a homepage, navigation and upcoming event cards.
            Include synthetic events across at least three categories. Let users search by event name and filter
            by category together, clear filters, and open event details. Provide a registration form with visible
            validation and confirmation, prevent duplicate registrations, and give users a My Registrations view
            where they can cancel registrations. Preserve registrations across reloads using localStorage.
            All actions are simulated locally and no data is sent to a server.
            """;

    private GeminiWebsiteBenchmark() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 4) throw new IllegalArgumentException("Expected daily limit, remaining quota, tooling and output.");
        int daily = Integer.parseInt(args[0]);
        int remaining = Integer.parseInt(args[1]);
        if (daily < 1 || remaining < 1 || remaining > daily) {
            throw new IllegalArgumentException("Use confirmed positive quota values, with remaining no greater than the daily limit.");
        }
        if (!"true".equals(System.getenv("SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED"))) {
            throw new IllegalStateException("Confirm use of the billing-disabled Gemini project before dispatch.");
        }
        String key = System.getenv("GEMINI_API_KEY");
        if (key == null || key.isBlank()) throw new IllegalStateException("GEMINI_API_KEY is unavailable in this terminal.");
        int requests = Math.min(4, remaining);
        Path tooling = Path.of(args[2]);
        Path output = Path.of(args[3]);
        if (!Files.isDirectory(output) || !output.isAbsolute()) throw new IllegalArgumentException("Output must be an isolated directory.");
        UUID project = UUID.randomUUID();
        UUID workflow = UUID.randomUUID();
        var env = new MockEnvironment().withProperty("GEMINI_API_KEY", key)
                .withProperty("SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED", "true");
        var options = new LinkedHashMap<String, String>();
        options.put("enabled", "true");
        options.put("allowed-workflows", project + "/" + workflow);
        options.put("gemini-free-tier", "true");
        options.put("gemini-daily-limit", args[0]);
        options.put("gemini-daily-remaining", args[1]);
        options.put("endpoint", OpenAiCompatibleGenerationProvider.GEMINI_ENDPOINT);
        options.put("model", OpenAiCompatibleGenerationProvider.GEMINI_MODEL);
        options.put("output-limit-field", "max_tokens");
        options.put("structured-output", "json-schema");
        options.put("max-requests", Integer.toString(requests));
        options.put("max-tokens", Integer.toString(TOKEN_CAP));
        options.put("max-estimated-cost-usd", "0");
        options.put("input-usd-per-million-tokens", "0");
        options.put("output-usd-per-million-tokens", "0");
        options.forEach((name, value) -> env.setProperty("app.generation.remote." + name, value));
        String route = "app.generation.capabilities.website.";
        env.setProperty(route + "provider", OpenAiCompatibleGenerationProvider.ID);
        env.setProperty(route + "model", OpenAiCompatibleGenerationProvider.GEMINI_MODEL);
        env.setProperty(route + "context", Integer.toString(CONTEXT));
        env.setProperty(route + "max-output", Integer.toString(FrontendWebsite.APP_OUTPUT));
        env.setProperty(route + "timeout", "120s");

        var mapper = new ObjectMapper();
        var limits = new RemoteGenerationLimits(env);
        var ai = new AiService(null, new OpenAiCompatibleGenerationProvider(env, limits, mapper), "llama3.2", env);
        var artifacts = new WorkflowArtifactService(ai, null, mapper, mock(WorkflowArtifactCheckpoint.class), null);
        var run = new WorkflowRun();
        run.setId(workflow);
        var task = new WorkflowTask(run, TaskStage.FRONTEND);
        System.out.printf("model=%s requestCap=%d reservedTokenCap=%d output=%s%n",
                OpenAiCompatibleGenerationProvider.GEMINI_MODEL, requests, TOKEN_CAP, output);
        try {
            limits.withinWorkflow(project, workflow, () -> {
                var bundle = artifacts.generateWebsiteBundle(task, REQUIREMENTS, tooling, output.resolve("dist"));
                for (var artifact : bundle.entrySet()) {
                    Path target = output.resolve(artifact.getKey());
                    try {
                        Files.createDirectories(target.getParent());
                        Files.writeString(target, artifact.getValue());
                    } catch (java.io.IOException exception) {
                        throw new IllegalStateException("Could not save validated source in the benchmark output directory.");
                    }
                    System.out.println("validated=" + artifact.getKey());
                }
                System.out.println("strictTypeScript=PASS productionBuild=PASS runtime=NOT_RUN");
            });
        } catch (RuntimeException failure) {
            String reason = String.valueOf(failure.getMessage()).replace(key, "[redacted]");
            System.err.println("FAIL " + WorkflowArtifactCheckpoint.sanitizeReason(reason));
            System.exit(report(limits, 1));
        }
        report(limits, 0);
    }

    private static int report(RemoteGenerationLimits limits, int status) {
        System.out.println("requestsDispatchedOrReserved=" + limits.geminiRequestCount());
        return status;
    }
}
