package com.solaraith.backend.service;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Flow;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.env.Environment;

final class OpenAiCompatibleGenerationProvider implements GenerationProvider {
    static final String ID = "openai-compatible";
    static final String GEMINI_MODEL = "gemini-3.5-flash-lite";
    static final String GEMINI_ENDPOINT = "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions";
    private static final java.util.concurrent.locks.ReentrantLock GEMINI_GENERATION = new java.util.concurrent.locks.ReentrantLock(true);
    private static final String ROOT = "app.generation.remote.";
    private static final int MAX_RESPONSE_BYTES = 2 * 1024 * 1024;
    private final Environment environment;
    private final RemoteGenerationLimits limits;
    private final ObjectMapper mapper;
    private final Transport transport;

    @FunctionalInterface
    interface Transport {
        HttpResponse<byte[]> send(HttpRequest request) throws IOException, InterruptedException;
    }

    OpenAiCompatibleGenerationProvider(Environment environment, RemoteGenerationLimits limits, ObjectMapper mapper) {
        this(environment, limits, mapper, defaultTransport());
    }

    OpenAiCompatibleGenerationProvider(Environment environment, RemoteGenerationLimits limits, ObjectMapper mapper,
            Transport transport) {
        this.environment = environment;
        this.limits = limits;
        this.mapper = mapper;
        this.transport = transport;
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Response generate(Request request) throws InterruptedException {
        // The worker may time out before this provider thread finishes accounting.
        try (var ignored = limits.retainProviderFence()) {
            if (!limits.geminiFreeTier()) return dispatch(request);
            GEMINI_GENERATION.lockInterruptibly();
            try {
                return dispatch(request);
            } finally {
                GEMINI_GENERATION.unlock();
            }
        }
    }

    private Response dispatch(Request request) throws InterruptedException {
        limits.authorize();
        boolean free = limits.geminiFreeTier();
        String key = environment.getProperty(free ? "GEMINI_API_KEY" : "SOLARAITH_OPENAI_COMPATIBLE_API_KEY", "");
        if (key.isBlank() || key.chars().anyMatch(c -> c < 33 || c > 126)) {
            throw failure("CREDENTIALS", "A valid remote credential must be supplied through the environment.");
        }
        URI endpoint = endpoint();
        var options = request.inference();
        if ("generativelanguage.googleapis.com".equalsIgnoreCase(endpoint.getHost()) && !free) {
            throw failure("CONFIGURATION", "The Gemini Developer API requires the free-tier profile.");
        }
        if (free && (!GEMINI_ENDPOINT.equals(endpoint.toString()) || !GEMINI_MODEL.equals(options.model()))) {
            throw failure("CONFIGURATION", "The Gemini free-tier profile accepts only its approved endpoint and model.");
        }
        if (options.context() == null || options.maxOutput() == null) {
            throw failure("CONFIGURATION", "Remote context and output limits are required.");
        }

        try {
            var body = new LinkedHashMap<String, Object>();
            body.put("model", options.model());
            body.put("stream", false);
            String field = environment.getProperty(ROOT + "output-limit-field", "max_completion_tokens");
            if (!List.of("max_completion_tokens", "max_tokens").contains(field)) {
                throw failure("CONFIGURATION", "Unsupported remote output-limit field.");
            }
            body.put(field, options.maxOutput());
            if (options.temperature() != null) body.put("temperature", options.temperature());

            var messages = new java.util.ArrayList<Map<String, String>>();
            if (request.schema() != null) {
                String mode = environment.getProperty(ROOT + "structured-output", "json-schema");
                switch (mode) {
                    case "json-schema" -> body.put("response_format", Map.of("type", "json_schema",
                            "json_schema", Map.of("name", "solaraith_artifact", "strict", true, "schema", request.schema())));
                    case "json-object" -> {
                        body.put("response_format", Map.of("type", "json_object"));
                        messages.add(Map.of("role", "system", "content", "Return one JSON object matching this schema: "
                                + mapper.writeValueAsString(request.schema())));
                    }
                    default -> throw failure("CONFIGURATION", "This remote route does not support requested structured output.");
                }
            }
            messages.add(Map.of("role", "user", "content", request.prompt()));
            body.put("messages", messages);
            byte[] payload = mapper.writeValueAsBytes(body);
            if (new String(payload, StandardCharsets.UTF_8).contains(key)
                    || request.prompt().contains(key)) {
                throw failure("CREDENTIALS", "Remote prompt contains credential material.");
            }
            if (payload.length + 64L > options.context()) {
                throw failure("CONTEXT", "Request exceeds the conservative remote context limit.");
            }
            HttpRequest http = HttpRequest.newBuilder(endpoint).timeout(options.timeout())
                    .header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(payload)).build();
            limits.reserve(request);
            request.dispatch().run();
            HttpResponse<byte[]> response = transport.send(http);
            int status = response.statusCode();
            if (status < 200 || status >= 300) {
                if (free && status >= 400) {
                    String reason = new String(response.body(), StandardCharsets.UTF_8).toLowerCase(java.util.Locale.ROOT);
                    if (status == 429 || status == 402 || reason.contains("billing") || reason.contains("payment")
                            || reason.contains("resource_exhausted") || reason.contains("quota")) {
                        limits.block();
                        throw failure("QUOTA_OR_BILLING", "Gemini quota or billing restriction stopped this run.");
                    }
                }
                if (status == 503) {
                    limits.deferAfterServiceUnavailable();
                    throw failure("TRANSIENT_HTTP_503", "Remote provider temporarily unavailable (HTTP 503).");
                }
                throw failure("HTTP_" + status, "Remote provider returned HTTP " + status + ".");
            }
            var decoded = decode(response.body(), key, request);
            if ((decoded.promptTokens() != null && decoded.promptTokens() > options.context())
                    || (decoded.completionTokens() != null && decoded.completionTokens() > options.maxOutput())) {
                limits.block();
                throw failure("BUDGET", "Provider reported usage above the configured request limits.");
            }
            return decoded;
        } catch (java.net.http.HttpTimeoutException exception) {
            throw new AiService.GenerationTimeout("Remote generation reached its configured timeout.");
        } catch (IOException | IllegalArgumentException exception) {
            throw failure("PROTOCOL", "Remote transport failed or returned an unreadable response.");
        }
    }

    private Response decode(byte[] response, String key, Request request) throws IOException {
        JsonNode json = mapper.readTree(response);
        if (json == null || !json.isObject()) throw failure("PROTOCOL", "Remote response is not a completion object.");
        JsonNode choice = json.path("choices").path(0);
        JsonNode content = choice.path("message").path("content");
        String finish = choice.path("finish_reason").asText("");
        boolean source = request.capability()==GenerationCapability.WEBSITE
                && (FrontendWebsite.APP.equals(request.artifactPath()) || FrontendWebsite.STYLE.equals(request.artifactPath()));
        var usage = json.path("usage");
        Integer prompt = tokenCount(usage.path("prompt_tokens"));
        Integer completion = tokenCount(usage.path("completion_tokens"));
        try {
            if (!choice.path("message").path("refusal").isMissingNode()
                    && !choice.path("message").path("refusal").isNull()
                    || (!List.of("stop", "length").contains(finish) && !(source && InteractiveComponent.truncated(finish)))) {
                throw failure("INCOMPLETE", "Remote provider returned a refusal or an unsupported completion outcome.");
            }
            if (!content.isTextual() || content.asText().isBlank() || content.asText().contains(key)) {
                throw failure("UNSAFE_RESPONSE", "Remote provider did not return safe artifact text.");
            }
            if (request.schema()!=null && finish.equals("stop")) {
                try {
                    var parsed = mapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(content.asText());
                    if (parsed == null || !parsed.isObject()) throw failure("SCHEMA", "Remote structured output is not a JSON object.");
                } catch (IOException exception) {
                    throw failure("SCHEMA", "Remote structured output is not a single JSON object.");
                }
            }
        } catch (AiService.GenerationFailure rejected) {
            // Report only safe usage metadata. A malformed structured response still consumed a reservation.
            if ((prompt!=null && prompt>request.inference().context()) ||
                    (completion!=null && completion>request.inference().maxOutput())) limits.block();
            else rejected.reportedUsage(prompt,completion,finish);
            throw rejected;
        }
        String model = json.path("model").asText(null);
        return new Response(content.asText(), model != null && model.contains(key) ? null : model,
                prompt, completion, finish);
    }

    private static Integer tokenCount(JsonNode node) {
        return node.isIntegralNumber() && node.canConvertToInt() && node.intValue() >= 0 ? node.intValue() : null;
    }

    private URI endpoint() {
        try {
            URI uri = URI.create(environment.getProperty(ROOT + "endpoint", ""));
            if ("https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null && uri.getUserInfo() == null
                    && uri.getQuery() == null && uri.getFragment() == null && uri.getPath().endsWith("/chat/completions")) {
                return uri;
            }
        } catch (IllegalArgumentException ignored) {
            // The configured URL is never included in a diagnostic.
        }
        throw failure("CONFIGURATION", "An approved HTTPS chat/completions endpoint is required.");
    }

    private static Transport defaultTransport() {
        var http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).build();
        return request -> http.send(request, ignored -> limitedBody());
    }

    private static HttpResponse.BodySubscriber<byte[]> limitedBody() {
        var delegate = HttpResponse.BodySubscribers.ofByteArray();
        return new HttpResponse.BodySubscriber<>() {
            private Flow.Subscription subscription;
            private long received;

            @Override public java.util.concurrent.CompletionStage<byte[]> getBody() { return delegate.getBody(); }
            @Override public void onSubscribe(Flow.Subscription subscription) {
                this.subscription = subscription;
                delegate.onSubscribe(subscription);
            }
            @Override public void onNext(List<ByteBuffer> buffers) {
                received += buffers.stream().mapToLong(ByteBuffer::remaining).sum();
                if (received > MAX_RESPONSE_BYTES) {
                    subscription.cancel();
                    delegate.onError(new IOException("Remote response exceeded its size limit."));
                    return;
                }
                delegate.onNext(buffers);
            }
            @Override public void onError(Throwable error) { delegate.onError(error); }
            @Override public void onComplete() { delegate.onComplete(); }
        };
    }

    private static AiService.GenerationFailure failure(String category, String reason) {
        return RemoteGenerationLimits.rejection(category, reason);
    }
}
