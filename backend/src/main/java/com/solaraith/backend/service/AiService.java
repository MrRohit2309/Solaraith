package com.solaraith.backend.service;

import java.util.Map;

import org.springframework.ai.chat.client.ChatClient;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.ai.ollama.api.OllamaOptions;

@Service
public class AiService {

    public record ArtifactResult(
            String content,
            String modelName,
            Integer promptTokens,
            Integer completionTokens,
            String finishReason,
            long durationMs
    ) {}

    private static final Logger LOG = LoggerFactory.getLogger(AiService.class);
    private final ChatClient chatClient;
    private final String modelName;

    public AiService(
            ChatClient.Builder chatClientBuilder,
            @Value("${spring.ai.ollama.chat.options.model:llama3.2}") String modelName
    ) {
        this.chatClient = chatClientBuilder.build();
        this.modelName = modelName;
    }

    public ArtifactResult generateArtifact(String prompt, Map<String, Object> schema, String path) {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("Prompt must not be blank");
        }
        long started = System.nanoTime();
        var options = OllamaOptions.builder().numCtx(8192).numPredict(2600).temperature(0.2);
        if (ApplicationContractFormat.PATH.equals(path)) {
            options.numCtx(12288).numPredict(4096);
        }
        if (schema != null) {
            options.format(schema);
        }
        var response = chatClient.prompt().user(prompt).options(options.build()).call().chatResponse();
        if (response == null || response.getResult() == null) {
            throw new IllegalStateException("Ollama returned no artifact");
        }
        var metadata = response.getMetadata();
        var usage = metadata == null ? null : metadata.getUsage();
        var result = response.getResult();
        var resultMetadata = result.getMetadata();
        String finish = resultMetadata == null ? null : resultMetadata.getFinishReason();
        Integer promptTokens = usage == null ? null : tokenCount(usage.getPromptTokens());
        Integer completionTokens = usage == null ? null : tokenCount(usage.getCompletionTokens());
        long durationMs = (System.nanoTime() - started) / 1_000_000;
        LOG.info("Ollama artifact path={} durationMs={} promptTokens={} completionTokens={} finishReason={}",
                path, durationMs, promptTokens, completionTokens, finish);
        return new ArtifactResult(
                result.getOutput() == null ? null : result.getOutput().getText(),
                modelName,
                promptTokens,
                completionTokens,
                finish,
                durationMs
        );
    }

    public String getModelName() {
        return modelName;
    }

    public String generate(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("Prompt must not be blank");
        }
        String response = chatClient.prompt().user(prompt).call().content();
        if (response == null) {
            throw new IllegalStateException("AI provider returned no content");
        }
        return response;
    }

    private Integer tokenCount(Number value) {
        return value == null ? null : value.intValue();
    }
}
