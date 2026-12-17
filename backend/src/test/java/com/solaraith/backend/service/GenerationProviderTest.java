package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

class GenerationProviderTest {
    private static final String CREDENTIAL = "test-credential-only";
    private static final UUID PROJECT = UUID.randomUUID();
    private static final UUID WORKFLOW = UUID.randomUUID();

    @Test void interactiveComponentUsesExistingRemoteConsentAndPerFileReservations() throws Exception {
        var env=configuration().withProperty("app.generation.remote.allowed-workflows","")
                .withProperty("app.generation.capabilities.website.provider","openai-compatible")
                .withProperty("app.generation.interactive.model","local-only");
        var limits=new RemoteGenerationLimits(env);
        var transport=mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var local=mock(GenerationProvider.class);
        var ai=service(env,limits,transport,local);
        var truncated=response(200,"""
                {"choices":[{"message":{"content":"{"},"finish_reason":"max_output_tokens"}],
                "usage":{"prompt_tokens":17,"completion_tokens":6}}
                """);
        when(transport.send(any())).thenReturn(truncated);
        Runnable generate=()->limits.withinWorkflow(PROJECT,WORKFLOW,()->{
            var result=ai.interactive("synthetic",InteractiveComponent.SCHEMA,FrontendWebsite.APP);
            assertEquals("remote-test",result.inference().model());
            assertTrue(InteractiveComponent.truncated(result.finishReason()));
            assertEquals(6,result.completionTokens());
        });
        assertEquals("CONSENT_REQUIRED",assertThrows(AiService.GenerationFailure.class,generate::run).category());
        verifyNoInteractions(transport);
        for(int i=0;i<2;i++) {
            limits.approveWorkflow(PROJECT,WORKFLOW);
            generate.run();
        }
        limits.approveWorkflow(PROJECT,WORKFLOW);
        assertEquals("BUDGET",assertThrows(AiService.GenerationFailure.class,generate::run).category());
        verify(transport,times(2)).send(any());
        verifyNoInteractions(local);
    }

    @Test
    void disabledRemoteDoesNotSendOrFallBackToLocal() throws Exception {
        var env = configuration().withProperty("app.generation.remote.enabled", "false");
        var limits = new RemoteGenerationLimits(env);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var local = mock(GenerationProvider.class);
        var service = service(env, limits, transport, local);
        var failure = assertThrows(AiService.GenerationFailure.class,
                () -> limits.withinWorkflow(PROJECT, WORKFLOW, () ->
                        service.generateArtifact("synthetic only", null, "frontend/src/App.tsx")));
        assertEquals("DISABLED", failure.category());
        verifyNoInteractions(transport, local);
    }

    @Test
    void missingConsentOrCredentialStopsBeforeTransport() {
        var env = configuration();
        var limits = new RemoteGenerationLimits(env);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var service = service(env, limits, transport, mock(GenerationProvider.class));
        assertEquals("CONSENT_REQUIRED", assertThrows(AiService.GenerationFailure.class,
                () -> service.generateArtifact("synthetic", null, "frontend/src/App.tsx")).category());
        env.setProperty("SOLARAITH_OPENAI_COMPATIBLE_API_KEY", "");
        assertEquals("CREDENTIALS", assertThrows(AiService.GenerationFailure.class,
                () -> limits.withinWorkflow(PROJECT, WORKFLOW, () ->
                        service.generateArtifact("synthetic", null, "frontend/src/App.tsx"))).category());
        verifyNoInteractions(transport);
    }

    @Test
    void structuredRequestUsesTokenLimitAndWorkflowBudgetSurvivesRetries() throws Exception {
        var env = configuration().withProperty("app.generation.remote.max-requests", "1");
        var limits = new RemoteGenerationLimits(env);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var captured = new AtomicReference<HttpRequest>();
        when(transport.send(any())).thenAnswer(invocation -> {
            captured.set(invocation.getArgument(0));
            return response(200, """
                    {"model":"remote-test","choices":[{"message":{"content":"{\\"ok\\":true}"},
                    "finish_reason":"stop"}],"usage":{"prompt_tokens":17,"completion_tokens":6}}
                    """);
        });
        var service = service(env, limits, transport, mock(GenerationProvider.class));
        var result = new AtomicReference<AiService.ArtifactResult>();
        Runnable send = () -> result.set(service.generateArtifact("synthetic only", Map.of("type", "object"),
                "frontend/src/App.tsx"));
        limits.withinWorkflow(PROJECT, WORKFLOW, send);
        assertEquals("openai-compatible", result.get().inference().provider());
        assertEquals("remote-test", result.get().modelName());
        assertEquals(17, result.get().promptTokens());
        assertEquals(6, result.get().completionTokens());
        assertEquals("stop", result.get().finishReason());
        assertEquals("Bearer " + CREDENTIAL, captured.get().headers().firstValue("Authorization").orElseThrow());
        String payload = body(captured.get());
        assertTrue(payload.contains("\"max_completion_tokens\":2600"));
        assertTrue(payload.contains("\"type\":\"json_schema\""));
        assertFalse(payload.contains(CREDENTIAL));
        assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class,
                () -> limits.withinWorkflow(PROJECT, WORKFLOW, send)).category());
        verify(transport, times(1)).send(any());
    }

    @Test
    void budgetsRejectBeforeTransportOnInsufficientTokensOrCost() {
        for (var property : Map.of("max-tokens", "8192", "max-estimated-cost-usd", "0.0000001").entrySet()) {
            var env = configuration().withProperty("app.generation.remote." + property.getKey(), property.getValue());
            var limits = new RemoteGenerationLimits(env);
            var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
            var service = service(env, limits, transport, mock(GenerationProvider.class));
            assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class,
                    () -> limits.withinWorkflow(PROJECT, WORKFLOW, () ->
                            service.generateArtifact("synthetic", null, "frontend/src/App.tsx"))).category());
            verifyNoInteractions(transport);
        }
    }

    @Test
    void errorsAndEchoesNeverExposeCredentialsOrFallback() throws Exception {
        var env = configuration();
        var limits = new RemoteGenerationLimits(env);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var httpError = response(429, CREDENTIAL + " raw provider error");
        var echoedSecret = response(200, """
                {"choices":[{"message":{"content":"test-credential-only"},"finish_reason":"stop"}]}
                """);
        var invalidJson = response(200, """
                {"choices":[{"message":{"content":"invalid JSON"},"finish_reason":"stop"}]}
                """);
        when(transport.send(any())).thenReturn(httpError, echoedSecret, invalidJson);
        var local = mock(GenerationProvider.class);
        var service = service(env, limits, transport, local);
        for (String category : new String[]{"HTTP_429", "UNSAFE_RESPONSE", "SCHEMA"}) {
            var failure = assertThrows(AiService.GenerationFailure.class,
                    () -> limits.withinWorkflow(PROJECT, WORKFLOW, () -> service.generateArtifact(
                            "synthetic", Map.of("type", "object"), "frontend/src/App.tsx")));
            assertEquals(category, failure.category());
            assertFalse(failure.getMessage().contains(CREDENTIAL));
            assertFalse(failure.getMessage().contains("raw provider error"));
        }
        verifyNoInteractions(local);
    }

    @Test
    void refusesCredentialMaterialInThePromptBeforeDispatch() {
        var env = configuration();
        var limits = new RemoteGenerationLimits(env);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var service = service(env, limits, transport, mock(GenerationProvider.class));
        var failure = assertThrows(AiService.GenerationFailure.class,
                () -> limits.withinWorkflow(PROJECT, WORKFLOW,
                        () -> service.generateArtifact("synthetic " + CREDENTIAL, null, "frontend/src/App.tsx")));
        assertEquals("CREDENTIALS", failure.category());
        assertFalse(failure.getMessage().contains(CREDENTIAL));
        verifyNoInteractions(transport);
    }

    @Test
    void reportedOverageBlocksFurtherRequestsForThatWorkflow() throws Exception {
        var env = configuration();
        var limits = new RemoteGenerationLimits(env);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var oversized = response(200, """
                {"choices":[{"message":{"content":"synthetic result"},"finish_reason":"stop"}],
                "usage":{"prompt_tokens":10,"completion_tokens":2601}}
                """);
        when(transport.send(any())).thenReturn(oversized);
        var service = service(env, limits, transport, mock(GenerationProvider.class));
        for (int run = 0; run < 2; run++) {
            assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class,
                    () -> limits.withinWorkflow(PROJECT, WORKFLOW, () ->
                            service.generateArtifact("synthetic", null, "frontend/src/App.tsx"))).category());
        }
        verify(transport, times(1)).send(any());
    }

    @Test
    void timeoutInterruptsRemoteTransport() throws Exception {
        var env = configuration().withProperty("app.generation.capabilities.frontend.timeout", "150ms");
        var limits = new RemoteGenerationLimits(env);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var cancelled = new CountDownLatch(1);
        when(transport.send(any())).thenAnswer(call -> {
            try {
                new CountDownLatch(1).await();
                throw new AssertionError("Transport must be interrupted.");
            } catch (InterruptedException interrupt) {
                cancelled.countDown();
                throw interrupt;
            }
        });
        var service = service(env, limits, transport, mock(GenerationProvider.class));
        assertThrows(AiService.GenerationTimeout.class, () -> limits.withinWorkflow(PROJECT, WORKFLOW,
                () -> service.generateArtifact("synthetic", null, "frontend/src/App.tsx")));
        assertTrue(cancelled.await(2, TimeUnit.SECONDS));
    }

    @Test
    void geminiAcceptsProviderMetadataAndUsesTheApprovedStructuredEndpoint() throws Exception {
        var env = geminiConfiguration();
        var limits = new RemoteGenerationLimits(env);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        when(transport.send(any())).thenAnswer(call -> {
            HttpRequest request = call.getArgument(0);
            assertEquals(OpenAiCompatibleGenerationProvider.GEMINI_ENDPOINT, request.uri().toString());
            assertEquals("Bearer " + CREDENTIAL, request.headers().firstValue("Authorization").orElseThrow());
            var payload = new ObjectMapper().readTree(body(request));
            assertEquals("json_schema", payload.path("response_format").path("type").asText());
            assertTrue(payload.has("max_tokens"));
            assertFalse(body(request).contains(CREDENTIAL));
            return response(200, """
                    {"model":"gemini-3.5-flash-lite","choices":[{"message":{
                    "content":"{\\"source\\":\\"fixture\\"}",
                    "extra_content":{"google":{"thought_signature":"opaque"}}},"finish_reason":"stop"}],
                    "usage":{"prompt_tokens":125,"completion_tokens":520}}
                    """);
        });
        var service = service(env, limits, transport, mock(GenerationProvider.class));
        limits.withinWorkflow(PROJECT, WORKFLOW, () -> {
            var result = service.generateArtifact("synthetic only", FrontendWebsite.SCHEMA, FrontendWebsite.APP);
            assertEquals(125, result.promptTokens());
            assertEquals(520, result.completionTokens());
            assertEquals("stop", result.finishReason());
            assertFalse(result.content().contains("thought_signature"));
        });
        assertEquals(1, limits.geminiRequestCount());
    }

    @Test
    void geminiConfirmsQuotaBeforeDispatchAndStopsAfterQuotaError() throws Exception {
        var env = geminiConfiguration();
        env.setProperty("app.generation.remote.gemini-daily-remaining", "");
        var limits = new RemoteGenerationLimits(env);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var service = service(env, limits, transport, mock(GenerationProvider.class));
        Runnable generate = () -> limits.withinWorkflow(PROJECT, WORKFLOW,
                () -> service.generateArtifact("synthetic", null, FrontendWebsite.APP));
        assertEquals("CONFIGURATION", assertThrows(AiService.GenerationFailure.class, generate::run).category());
        verifyNoInteractions(transport);
        env.setProperty("app.generation.remote.gemini-daily-remaining", "2");
        var throttled = response(429, CREDENTIAL);
        when(transport.send(any())).thenReturn(throttled);
        var failure = assertThrows(AiService.GenerationFailure.class, generate::run);
        assertEquals("QUOTA_OR_BILLING", failure.category());
        assertFalse(failure.getMessage().contains(CREDENTIAL));
        assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class, generate::run).category());
        verify(transport, times(1)).send(any());
    }

    @Test
    void gemini503DefersOnlyTheNextEligibleDispatchAndPreservesScopeBudget() throws Exception {
        var env = geminiConfiguration()
                .withProperty("app.generation.capabilities.frontend.context", "12000")
                .withProperty("app.generation.capabilities.frontend.max-output", "8192")
                .withProperty("app.generation.remote.max-requests", "2")
                .withProperty("app.generation.remote.max-tokens", "40384");
        var clock = new java.util.concurrent.atomic.AtomicLong();
        var delay = new java.util.concurrent.atomic.AtomicLong();
        var limits = new RemoteGenerationLimits(env, clock::get, nanos -> {
            delay.addAndGet(nanos);
            clock.addAndGet(nanos);
        });
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var unavailable = response(503, "Temporary upstream unavailability");
        var success = response(200, """
                {"choices":[{"message":{"content":"synthetic result"},"finish_reason":"stop"}]}
                """);
        when(transport.send(any())).thenReturn(unavailable, success);
        var local = mock(GenerationProvider.class);
        var ai = service(env, limits, transport, local);
        Runnable send = () -> limits.withinWorkflow(PROJECT, WORKFLOW,
                () -> ai.generateArtifact("synthetic", null, FrontendWebsite.APP));
        assertEquals("TRANSIENT_HTTP_503", assertThrows(AiService.GenerationFailure.class, send::run).category());
        verify(transport, times(1)).send(any());
        assertEquals(0, delay.get());
        clock.addAndGet(TimeUnit.SECONDS.toNanos(2));

        send.run();
        assertEquals(TimeUnit.SECONDS.toNanos(8), delay.get());
        assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class, send::run).category());
        assertEquals(2, limits.geminiRequestCount());
        assertEquals(TimeUnit.SECONDS.toNanos(8), delay.get());
        verify(transport, times(2)).send(any());
        verifyNoInteractions(local);
    }

    @Test
    void gemini503DoesNotWaitOrDispatchWhenTokenReservationIsExhausted() throws Exception {
        var env = geminiConfiguration().withProperty("app.generation.remote.max-tokens", "10792");
        var limits = new RemoteGenerationLimits(env, () -> 0, nanos -> fail("Exhausted budget must not sleep"));
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var unavailable = response(503, "Unavailable");
        when(transport.send(any())).thenReturn(unavailable);
        var ai = service(env, limits, transport, mock(GenerationProvider.class));
        Runnable send = () -> limits.withinWorkflow(PROJECT, WORKFLOW,
                () -> ai.generateArtifact("synthetic", null, FrontendWebsite.APP));
        assertEquals("TRANSIENT_HTTP_503", assertThrows(AiService.GenerationFailure.class, send::run).category());
        assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class, send::run).category());
        assertEquals(1, limits.geminiRequestCount());
        verify(transport, times(1)).send(any());
    }

    @Test
    void gemini503AppliesExponentialBackoffAndPreservesLedgerAcrossFreshRecoveryAuthorization() throws Exception {
        var env = geminiConfiguration()
                .withProperty("app.generation.remote.allowed-workflows", "")
                .withProperty("app.generation.remote.gemini-daily-remaining", "5")
                .withProperty("app.generation.capabilities.website.provider", "openai-compatible")
                .withProperty("app.generation.capabilities.website.context", "12000")
                .withProperty("app.generation.capabilities.website.max-output", "8192")
                .withProperty("app.generation.remote.max-requests", "4")
                .withProperty("app.generation.remote.max-tokens", "80768");
        var clock = new java.util.concurrent.atomic.AtomicLong();
        var delays = new java.util.ArrayList<Long>();
        var limits = new RemoteGenerationLimits(env, clock::get, nanos -> {
            delays.add(nanos);
            clock.addAndGet(nanos);
        });
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var unavailable = response(503, "Temporary upstream unavailability");
        var success = response(200, """
                {"choices":[{"message":{"content":"{\\"source\\":\\"recovered\\"}"},"finish_reason":"stop"}]}
                """);
        when(transport.send(any())).thenReturn(unavailable, unavailable, unavailable, success);
        var ai = service(env, limits, transport, mock(GenerationProvider.class));
        Runnable sendApp = () -> limits.withinWorkflow(PROJECT, WORKFLOW,
                () -> ai.generateArtifact("synthetic", null, FrontendWebsite.APP, GenerationCapability.WEBSITE));

        limits.approveWorkflow(PROJECT, WORKFLOW);
        assertEquals("TRANSIENT_HTTP_503", assertThrows(AiService.GenerationFailure.class, sendApp::run).category());
        limits.approveWorkflow(PROJECT, WORKFLOW);
        assertEquals("TRANSIENT_HTTP_503", assertThrows(AiService.GenerationFailure.class, sendApp::run).category());
        limits.approveWorkflow(PROJECT, WORKFLOW);
        assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class, sendApp::run).category());
        assertEquals(2, limits.geminiRequestCount());

        // Fresh recovery authorization allows retrying the file within the remaining workflow budget,
        // while keeping the cumulative request ledger and exponential 503 backoff intact.
        limits.approveRecovery(PROJECT, WORKFLOW);
        assertEquals("TRANSIENT_HTTP_503", assertThrows(AiService.GenerationFailure.class, sendApp::run).category());
        limits.approveWorkflow(PROJECT, WORKFLOW);
        sendApp.run();

        assertEquals(java.util.List.of(
                TimeUnit.SECONDS.toNanos(10),
                TimeUnit.SECONDS.toNanos(20),
                TimeUnit.SECONDS.toNanos(40)), delays);
        assertEquals(4, limits.geminiRequestCount());

        // Once max-requests (4) is exhausted, even another recovery authorization cannot bypass the ledger.
        limits.approveRecovery(PROJECT, WORKFLOW);
        assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class, () -> limits.withinWorkflow(PROJECT, WORKFLOW,
                () -> ai.generateArtifact("synthetic", null, FrontendWebsite.STYLE))).category());
        verify(transport, times(4)).send(any());
    }

    @Test
    void websiteFilesUseSeparateOutputCeilingsAndCannotSpendEachOthersRequestAllowance() throws Exception {
        var env = geminiConfiguration()
                .withProperty("app.generation.remote.gemini-daily-remaining", "4")
                .withProperty("app.generation.remote.max-requests", "4")
                .withProperty("app.generation.remote.max-tokens", "51768")
                .withProperty("app.generation.capabilities.website.provider", "openai-compatible")
                .withProperty("app.generation.capabilities.website.context", "8192")
                .withProperty("app.generation.capabilities.website.max-output", "6000");
        var clock = new java.util.concurrent.atomic.AtomicLong();
        var limits = new RemoteGenerationLimits(env, clock::get, clock::addAndGet);
        var transport = mock(OpenAiCompatibleGenerationProvider.Transport.class);
        var outputs = new java.util.ArrayList<Integer>();
        var accepted = response(200, """
                {"choices":[{"message":{"content":"synthetic"},"finish_reason":"stop"}]}
                """);
        when(transport.send(any())).thenAnswer(call -> {
            outputs.add(new ObjectMapper().readTree(body(call.getArgument(0))).path("max_tokens").asInt());
            return accepted;
        });
        var ai = service(env, limits, transport, mock(GenerationProvider.class));
        java.util.function.Consumer<String> send = path -> limits.withinWorkflow(PROJECT, WORKFLOW,
                () -> ai.generateArtifact("synthetic", null, path, GenerationCapability.WEBSITE));
        send.accept(FrontendWebsite.APP);
        send.accept(FrontendWebsite.APP);
        assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class,
                () -> send.accept(FrontendWebsite.APP)).category());
        send.accept(FrontendWebsite.STYLE);
        send.accept(FrontendWebsite.STYLE);
        assertEquals("BUDGET", assertThrows(AiService.GenerationFailure.class,
                () -> send.accept(FrontendWebsite.STYLE)).category());
        assertEquals(java.util.List.of(6000, 6000, 3500, 3500), outputs);
        assertEquals(4, limits.geminiRequestCount());
    }

    @Test
    void activationEnvironmentRoutesOnlyTheWebsiteCapabilityToGemini() {
        var env = new org.springframework.core.env.StandardEnvironment();
        env.getPropertySources().addFirst(new org.springframework.core.env.SystemEnvironmentPropertySource(
                "websiteActivation", Map.of(
                        "APP_GENERATION_CAPABILITIES_WEBSITE_PROVIDER", "openai-compatible",
                        "APP_GENERATION_CAPABILITIES_WEBSITE_CONTEXT", "12000",
                        "APP_GENERATION_CAPABILITIES_WEBSITE_MAX_OUTPUT", "8192",
                        "SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED", "true",
                        "APP_GENERATION_REMOTE_MODEL", OpenAiCompatibleGenerationProvider.GEMINI_MODEL)));
        var ai = new AiService((GenerationProvider) null, null, "llama3.2", env);
        var website = ai.inference(GenerationCapability.WEBSITE, true);
        assertEquals(OpenAiCompatibleGenerationProvider.ID, website.provider());
        assertEquals(OpenAiCompatibleGenerationProvider.GEMINI_MODEL, website.model());
        assertEquals(8192, website.maxOutput());
        assertEquals("ollama", ai.inference(GenerationCapability.FRONTEND, true).provider());
    }

    private static MockEnvironment geminiConfiguration() {
        return configuration()
                .withProperty("app.generation.remote.gemini-free-tier", "true")
                .withProperty("SOLARAITH_GEMINI_FREE_PROJECT_CONFIRMED", "true")
                .withProperty("app.generation.remote.gemini-daily-limit", "20")
                .withProperty("app.generation.remote.gemini-daily-remaining", "2")
                .withProperty("app.generation.remote.model", OpenAiCompatibleGenerationProvider.GEMINI_MODEL)
                .withProperty("app.generation.remote.endpoint", OpenAiCompatibleGenerationProvider.GEMINI_ENDPOINT)
                .withProperty("app.generation.remote.output-limit-field", "max_tokens")
                .withProperty("app.generation.remote.max-estimated-cost-usd", "0")
                .withProperty("app.generation.remote.input-usd-per-million-tokens", "0")
                .withProperty("app.generation.remote.output-usd-per-million-tokens", "0")
                .withProperty("GEMINI_API_KEY", CREDENTIAL);
    }

    private static MockEnvironment configuration() {
        return new MockEnvironment().withProperty("app.generation.remote.enabled", "true")
                .withProperty("app.generation.remote.allowed-workflows", PROJECT + "/" + WORKFLOW)
                .withProperty("app.generation.remote.model", "remote-test")
                .withProperty("app.generation.remote.endpoint", "https://example.invalid/v1/chat/completions")
                .withProperty("app.generation.remote.max-requests", "8")
                .withProperty("app.generation.remote.max-tokens", "100000")
                .withProperty("app.generation.remote.max-estimated-cost-usd", "1")
                .withProperty("app.generation.remote.input-usd-per-million-tokens", "1")
                .withProperty("app.generation.remote.output-usd-per-million-tokens", "1")
                .withProperty("app.generation.capabilities.frontend.provider", "openai-compatible")
                .withProperty("SOLARAITH_OPENAI_COMPATIBLE_API_KEY", CREDENTIAL);
    }

    private static AiService service(MockEnvironment env, RemoteGenerationLimits limits,
            OpenAiCompatibleGenerationProvider.Transport transport, GenerationProvider local) {
        return new AiService(local, new OpenAiCompatibleGenerationProvider(env, limits, new ObjectMapper(), transport),
                "llama3.2", env);
    }

    @SuppressWarnings("unchecked")
    private static HttpResponse<byte[]> response(int status, String body) {
        HttpResponse<byte[]> response = mock(HttpResponse.class);
        when(response.statusCode()).thenReturn(status);
        when(response.body()).thenReturn(body.getBytes(StandardCharsets.UTF_8));
        return response;
    }

    private static String body(HttpRequest request) throws Exception {
        var output = new java.io.ByteArrayOutputStream();
        var done = new CountDownLatch(1);
        request.bodyPublisher().orElseThrow().subscribe(new java.util.concurrent.Flow.Subscriber<>() {
            @Override public void onSubscribe(java.util.concurrent.Flow.Subscription subscription) {
                subscription.request(Long.MAX_VALUE);
            }
            @Override public void onNext(java.nio.ByteBuffer buffer) {
                byte[] bytes = new byte[buffer.remaining()];
                buffer.get(bytes);
                output.writeBytes(bytes);
            }
            @Override public void onError(Throwable throwable) { done.countDown(); }
            @Override public void onComplete() { done.countDown(); }
        });
        assertTrue(done.await(1, TimeUnit.SECONDS));
        return output.toString(StandardCharsets.UTF_8);
    }
}
