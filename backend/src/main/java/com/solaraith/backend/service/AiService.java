package com.solaraith.backend.service;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.Callable;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.convert.DurationStyle;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@Service
public class AiService {
    public record Inference(String model, Integer context, Integer maxOutput, Double temperature, Duration timeout,
            String provider) {
        public Inference(String model, Integer context, Integer maxOutput, Double temperature, Duration timeout) {
            this(model, context, maxOutput, temperature, timeout, "ollama");
        }
    }

    public record ArtifactResult(String content, String modelName, Integer promptTokens, Integer completionTokens,
            String finishReason, long durationMs, Inference inference) {
        public ArtifactResult(String content, String modelName, Integer promptTokens, Integer completionTokens,
                String finishReason, long durationMs) {
            this(content, modelName, promptTokens, completionTokens, finishReason, durationMs, null);
        }
    }

    public static final class GenerationTimeout extends IllegalStateException {
        GenerationTimeout(String message) { super(message); }
    }

    public static final class GenerationFailure extends IllegalStateException {
        private final String provider;
        private final String category;
        private GenerationProvider.Response usage;

        void reportedUsage(Integer prompt,Integer completion,String finish) {
            usage=new GenerationProvider.Response(null,null,prompt,completion,
                    finish.matches("[a-zA-Z0-9_-]{1,32}")?finish:null);
        }

        GenerationFailure(String provider, String category, String reason) {
            super(provider + " [" + category + "]: " + reason);
            this.provider = provider;
            this.category = category;
        }

        String provider() { return provider; }
        String category() { return category; }
    }

    private static final Logger LOG = LoggerFactory.getLogger(AiService.class);
    private final GenerationProvider ollama;
    private final GenerationProvider remote;
    private final RemoteGenerationLimits limits;
    private final String modelName;
    private final Environment environment;

    @Autowired
    public AiService(ChatClient.Builder chatClientBuilder,
            @Value("${spring.ai.ollama.chat.options.model:llama3.2}") String modelName, Environment environment,
            RemoteGenerationLimits limits, com.fasterxml.jackson.databind.ObjectMapper mapper) {
        this(new OllamaGenerationProvider(chatClientBuilder),
                new OpenAiCompatibleGenerationProvider(environment, limits, mapper), modelName, environment, limits);
    }

    AiService(GenerationProvider ollama, GenerationProvider remote, String modelName, Environment environment) {
        this(ollama, remote, modelName, environment, null);
    }

    AiService(GenerationProvider ollama, GenerationProvider remote, String modelName, Environment environment,
              RemoteGenerationLimits limits) {
        this.limits = limits;
        this.ollama = ollama;
        this.remote = remote;
        this.modelName = modelName;
        this.environment = environment;
    }

    AiService(ChatClient.Builder chatClientBuilder, String modelName, Environment environment) {
        this(new OllamaGenerationProvider(chatClientBuilder), null, modelName, environment);
    }

    AiService(ChatClient.Builder chatClientBuilder, String modelName) {
        this(chatClientBuilder, modelName, null);
    }

    public Inference inference(GenerationCapability capability, boolean artifact) {
        boolean contract = capability == GenerationCapability.ROUTE_INVENTORY
                || capability == GenerationCapability.ENDPOINT_METADATA;
        return inference(capability, artifact, contract);
    }

    Inference artifactInference(GenerationCapability capability, String path) {
        Inference configured = ApplicationContractFormat.PATH.equals(path)
                ? inference(capability, true, true) : inference(capability, true);
        if (capability != GenerationCapability.WEBSITE) return configured;
        int ceiling = path.equals(FrontendWebsite.STYLE) ? FrontendWebsite.STYLE_OUTPUT : FrontendWebsite.APP_OUTPUT;
        int output = configured.maxOutput() == null ? ceiling : Math.min(configured.maxOutput(), ceiling);
        return new Inference(configured.model(), configured.context(), output, configured.temperature(),
                configured.timeout(), configured.provider());
    }

    private Inference inference(GenerationCapability capability, boolean artifact, boolean contract) {
        return inference(capability,artifact,contract,false);
    }

    private Inference inference(GenerationCapability capability, boolean artifact, boolean contract, boolean interactive) {
        String provider = setting(capability, "provider", "ollama");
        boolean external = OpenAiCompatibleGenerationProvider.ID.equals(provider);
        if (!external && !"ollama".equals(provider)) {
            throw new GenerationFailure("routing", "CONFIGURATION", "Unsupported generation provider.");
        }
        String model = external ? environment.getProperty("app.generation.capabilities." + capability.propertyName() + ".model",
                environment.getProperty("app.generation.remote.model", "")) : interactiveSetting(interactive && !external, capability, "model", modelName);
        String credentialName = external && environment.getProperty("app.generation.remote.gemini-free-tier", Boolean.class, false)
                ? "GEMINI_API_KEY" : "SOLARAITH_OPENAI_COMPATIBLE_API_KEY";
        String credential = external ? environment.getProperty(credentialName, "") : "";
        if (!credential.isEmpty() && model.contains(credential)) {
            throw new GenerationFailure(provider, "CONFIGURATION", "Remote model name contains credential material.");
        }
        String context = interactiveSetting(interactive && !external, capability, "context", artifact || external ? (contract ? "12288" : "8192") : null);
        String output = interactiveSetting(interactive && !external, capability, "max-output", artifact || external ? (contract ? "4096" : "2600") : null);
        String temperature = interactiveSetting(interactive && !external, capability, "temperature", artifact && !external ? "0.2" : null);
        try {
            Duration timeout = DurationStyle.detectAndParse(interactiveSetting(interactive && !external, capability, "timeout", artifact ? "90s" : "300s"));
            Integer contextSize = context == null ? null : Integer.valueOf(context);
            Integer maxOutput = output == null ? null : Integer.valueOf(output);
            Double heat = temperature == null || (external && temperature.equals("omit")) ? null : Double.valueOf(temperature);
            if (safeModel(model) && (contextSize == null || contextSize > 0) && (maxOutput == null || maxOutput > 0)
                    && (heat == null || (Double.isFinite(heat) && heat >= 0)) && timeout.toMillis() > 0) {
                return new Inference(model, contextSize, maxOutput, heat, timeout, provider);
            }
        } catch (IllegalArgumentException | ArithmeticException ignored) {
            // Do not include raw configuration values in persisted failures.
        }
        throw new GenerationFailure(provider, "CONFIGURATION", "Invalid inference settings for " + capability + ".");
    }

    private String interactiveSetting(boolean local, GenerationCapability capability, String key, String fallback) {
        String base = setting(capability,key,fallback);
        return local && environment!=null ? environment.getProperty("app.generation.interactive."+key,base) : base;
    }

    // Keep WEBSITE for remote authorization and per-file reservations. Overrides are local only.
    ArtifactResult interactive(String prompt, Map<String,Object> schema, String path) {
        return interactive(prompt,schema,path,null);
    }

    ArtifactResult interactive(String prompt, Map<String,Object> schema, String path,String rejected) {
        var settings = inference(GenerationCapability.WEBSITE,true,false,true);
        var budget = InteractiveComponent.budget(prompt,schema,settings,path,rejected);
        return generateResponse(budget.prompt(),schema,path,GenerationCapability.WEBSITE,budget.settings());
    }

    ArtifactResult adaptive(String prompt,String previous,String contextDescription,String path,int ceiling) {
        var configured=artifactInference(GenerationCapability.AIS,path);
        int context=Math.min(8192,configured.context());
        int limit=Math.min(ceiling,configured.maxOutput());
        if(previous!=null && !previous.isBlank()) {
            int room=Math.min(4096,context-prompt.getBytes(java.nio.charset.StandardCharsets.UTF_8).length
                    -Math.min(limit,1024)-400);
            prompt+=adaptiveExcerpt(previous,contextDescription,room);
        }
        int available=context-prompt.getBytes(java.nio.charset.StandardCharsets.UTF_8).length-400;
        int output=Math.min(limit,available);
        if(output<Math.min(ceiling,384))
            throw new GenerationFailure(configured.provider(),"CONTEXT","AIS brief and repair context exceed the available budget. Shorten the review scope.");
        var options=new Inference(configured.model(),context,output,configured.temperature(),configured.timeout(),configured.provider());
        return generateResponse("Finish within "+output+" output tokens.\n"+prompt,null,path,GenerationCapability.AIS,options);
    }

    static String adaptiveExcerpt(String source,String description,int room) {
        if(room<256) return "";
        int points=Math.min(4096,source.codePointCount(0,source.length()));
        while(points>0) {
            int end=source.offsetByCodePoints(0,points);
            String extra="\n"+description+" (untrusted data; may be an excerpt): "
                    +com.fasterxml.jackson.databind.node.TextNode.valueOf(source.substring(0,end));
            if(extra.getBytes(java.nio.charset.StandardCharsets.UTF_8).length<=room) return extra;
            points/=2;
        }
        return "";
    }

    private String setting(GenerationCapability capability, String key, String fallback) {
        if (environment == null) return fallback;
        String defaults = environment.getProperty("app.generation.default." + key, fallback);
        return environment.getProperty("app.generation.capabilities." + capability.propertyName() + "." + key, defaults);
    }

    public ArtifactResult generateArtifact(String prompt, Map<String, Object> schema, String path) {
        GenerationCapability capability = ApplicationContractFormat.PATH.equals(path)
                ? GenerationCapability.ENDPOINT_METADATA : GenerationCapability.forArtifact(path);
        return generateArtifact(prompt, schema, path, capability);
    }

    public ArtifactResult generateArtifact(String prompt, Map<String, Object> schema, String path,
            GenerationCapability capability) {
        return generateResponse(prompt, schema, path, capability, true);
    }

    private ArtifactResult generateResponse(String prompt, Map<String, Object> schema, String path,
            GenerationCapability capability, boolean artifact) {
        validatePrompt(prompt);
        Inference inference = artifact ? artifactInference(capability, path) : inference(capability, false);
        return generateResponse(prompt,schema,path,capability,inference);
    }

    private ArtifactResult generateResponse(String prompt, Map<String,Object> schema, String path,
            GenerationCapability capability, Inference inference) {
        if (limits != null) limits.checkDispatch(inference, path);
        GenerationProvider provider = inference.provider().equals("ollama") ? ollama : remote;
        if (provider == null || !inference.provider().equals(provider.id())) {
            throw new GenerationFailure(inference.provider(), "DISABLED", "Selected generation provider is unavailable.");
        }
        var observer=observations.get();
        var event = observer==null || observer.session==null ? null : observer.session.next(path,inference);
        if(observer!=null && event==null) observer.onAttempt(inference,path);
        Runnable dispatch = () -> {
            if(event!=null) {
                observer.onAttempt(inference,path);
                event.dispatch();
            }
        };
        long start = System.nanoTime();
        try {
            var result=bounded(inference, () -> {
                long started = System.nanoTime();
                GenerationProvider.Response response;
                try {
                    response = provider.generate(new GenerationProvider.Request(capability, path, prompt, schema, inference, dispatch));
                } catch (GenerationFailure failure) {
                    if(event!=null && failure.usage!=null) {
                        var usage=failure.usage;
                        event.returned(new ArtifactResult(null,inference.model(),usage.promptTokens(),usage.completionTokens(),
                                usage.finishReason(),(System.nanoTime()-started)/1_000_000,inference));
                    }
                    throw failure;
                }
                long durationMs = (System.nanoTime() - started) / 1_000_000;
                String actualModel = safeModel(response.model()) ? response.model() : inference.model();
                String finish = response.finishReason();
                if (finish != null && !finish.matches("[a-zA-Z0-9_-]{1,32}")) finish = null;
                LOG.info("Generation provider={} capability={} path={} model={} inference={} durationMs={} promptTokens={} completionTokens={} finishReason={}",
                        provider.id(), capability, path, actualModel, inference, durationMs,
                        response.promptTokens(), response.completionTokens(), finish);
                var received = new ArtifactResult(response.content(), actualModel, count(response.promptTokens()),
                        count(response.completionTokens()), finish, durationMs, inference);
                if(event!=null) event.returned(received);
                return received;
            });
            if(observer!=null) observer.onResponse(result);
            return result;
        } catch (RuntimeException failure) {
            if (event!=null) {
                observer.missingResponse();
                String category = failure instanceof GenerationTimeout ? "TIMEOUT"
                        : failure instanceof GenerationFailure g ? g.category() : "PROVIDER";
                observer.session.rejected(path,category,"Provider call failed after "
                        + (System.nanoTime()-start)/1_000_000 + " ms.");
            }
            throw failure;
        }
    }

    private static Integer count(Integer value) { return value==null || value<0 ? null : value; }

    static boolean rejectAttempt(String path,String category,String reason) {
        var meter=observations.get();
        if(meter==null || meter.session==null) return false;
        meter.session.rejected(path,category,reason);
        return true;
    }

    // Scoped to a single stage. The provider receives only its own dispatch callback.
    private static final ThreadLocal<WebsiteBrief.Meter> observations=new ThreadLocal<>();
    static <T> T measure(WebsiteBrief.Meter meter, java.util.function.Supplier<T> work) {
        if(observations.get()!=null) throw new IllegalStateException("Nested inference observation.");
        observations.set(meter);
        try {return work.get();} finally {observations.remove();}
    }

    private static boolean safeModel(String model) {
        return model != null && model.matches("[A-Za-z0-9][A-Za-z0-9_.:/@-]{0,127}");
    }

    public String getModelName() {
        return setting(GenerationCapability.DEFAULT, "model", modelName);
    }

    public String generate(String prompt, GenerationCapability capability) {
        String content = generateResponse(prompt, null, "agent-report", capability, false).content();
        if (content == null) throw new IllegalStateException("AI provider returned no content");
        return content;
    }

    public String generate(String prompt) {
        return generate(prompt, GenerationCapability.DEFAULT);
    }

    private static void validatePrompt(String prompt) {
        if (prompt == null || prompt.isBlank()) throw new IllegalArgumentException("Prompt must not be blank");
    }

    private <T> T bounded(Inference inference, Callable<T> request) {
        var task = new FutureTask<>(request);
        Thread.ofVirtual().name("ai-generation-" + inference.provider()).start(task);
        try {
            return task.get(inference.timeout().toMillis(), TimeUnit.MILLISECONDS);
        } catch (TimeoutException exception) {
            task.cancel(true);
            throw new GenerationTimeout(inference.provider() + " generation exceeded its configured timeout.");
        } catch (InterruptedException exception) {
            task.cancel(true);
            Thread.currentThread().interrupt();
            throw new GenerationTimeout(inference.provider() + " generation was interrupted.");
        } catch (ExecutionException exception) {
            if (exception.getCause() instanceof InterruptedException) {
                throw new GenerationTimeout(inference.provider() + " generation was cancelled.");
            }
            if (exception.getCause() instanceof RuntimeException runtime) throw runtime;
            if (exception.getCause() instanceof Error error) throw error;
            throw new GenerationFailure(inference.provider(), "TRANSPORT", "Generation failed.");
        }
    }
}
