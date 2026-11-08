package com.solaraith.backend.service;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.stereotype.Service;

@Service
public class AiService {

    private final ChatClient chatClient;

    public AiService(ChatClient.Builder chatClientBuilder) {
        this.chatClient = chatClientBuilder.build();
    }

    public String generate(String prompt) {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("Prompt must not be blank");
        }

        String response = chatClient.prompt()
                .user(prompt)
                .call()
                .content();

        if (response == null) {
            throw new IllegalStateException("AI provider returned no content");
        }

        return response;
    }
}
