package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

class AiServiceTest {

    @Test
    void generateReturnsChatClientContent() {
        ChatClient.Builder builder = org.mockito.Mockito.mock(
                ChatClient.Builder.class
        );
        ChatClient chatClient = org.mockito.Mockito.mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec request = org.mockito.Mockito.mock(
                ChatClient.ChatClientRequestSpec.class
        );
        ChatClient.CallResponseSpec response = org.mockito.Mockito.mock(
                ChatClient.CallResponseSpec.class
        );

        when(builder.build()).thenReturn(chatClient);
        when(chatClient.prompt()).thenReturn(request);
        when(request.user("test prompt")).thenReturn(request);
        when(request.options(org.mockito.ArgumentMatchers.any())).thenReturn(request);
        when(request.call()).thenReturn(response);
        when(response.chatResponse()).thenReturn(new org.springframework.ai.chat.model.ChatResponse(java.util.List.of(
                new org.springframework.ai.chat.model.Generation(new org.springframework.ai.chat.messages.AssistantMessage("generated text")))));

        AiService service = new AiService(builder, "llama3.2");

        assertEquals("generated text", service.generate("test prompt"));
        verify(request).user("test prompt");
    }

    @Test
    void routesCapabilitiesIndependentlyWithoutChangingTheDefault() {
        var builder = org.mockito.Mockito.mock(ChatClient.Builder.class);
        var config = new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.generation.capabilities.route-inventory.model", "qwen2.5-coder:3b")
                .withProperty("app.generation.capabilities.route-inventory.context", "4096")
                .withProperty("app.generation.capabilities.route-inventory.max-output", "900")
                .withProperty("app.generation.capabilities.route-inventory.temperature", "0.1")
                .withProperty("app.generation.capabilities.route-inventory.timeout", "30s");
        var service = new AiService(builder, "llama3.2", config);
        var routed = service.inference(GenerationCapability.ROUTE_INVENTORY, true);
        assertEquals(new AiService.Inference("qwen2.5-coder:3b", 4096, 900, 0.1, java.time.Duration.ofSeconds(30)), routed);
        assertEquals("llama3.2", service.inference(GenerationCapability.FRONTEND, true).model());
        assertEquals(12288, service.inference(GenerationCapability.ENDPOINT_METADATA, true).context());
    }

    @Test
    void generateRejectsBlankPrompt() {
        ChatClient.Builder builder = org.mockito.Mockito.mock(
                ChatClient.Builder.class
        );

        AiService service = new AiService(builder, "llama3.2");

        assertThrows(
                IllegalArgumentException.class,
                () -> service.generate(" ")
        );
    }
}
