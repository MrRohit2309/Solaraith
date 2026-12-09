package com.solaraith.backend.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class WebsiteBriefTest {
    private final AiService ai = mock(AiService.class);
    private final GenerationCapability role = GenerationCapability.ARCHITECTURE;

    private void respond(String text) {
        when(ai.generateArtifact(anyString(), anyMap(), eq("studio/architecture.json"), eq(role)))
                .thenAnswer(call -> {
                    var schema = new ObjectMapper().valueToTree(call.getArgument(1, java.util.Map.class));
                    assertEquals(1, schema.at("/properties/plan/minLength").asInt());
                    assertEquals(450, schema.at("/properties/plan/maxLength").asInt());
                    return new AiService.ArtifactResult(text, "fixture", 5, 7, "stop", 3);
                });
    }

    @Test void acceptsTheBoundaryAndNamesAnOversizeField() {
        String text = "a".repeat(450);
        respond("{\"plan\":\""+text+"\"}");
        assertEquals(text, WebsiteBrief.ask(ai,role,"Design","Request","plan").get("plan").textValue());
        respond("{\"plan\":\""+text+"b\"}");
        var failure = assertThrows(IllegalArgumentException.class, () -> WebsiteBrief.ask(ai,role,"Design","Request","plan"));
        assertEquals("Invalid architecture response (plan exceeds 450 characters).",failure.getMessage());
    }

    @ParameterizedTest
    @CsvSource(delimiter='|', value={
            "{}|missing field plan",
            "{\"plan\":[]}|plan requires nonblank text",
            "{\"plan\":\"x\",\"other\":\"hidden\"}|unexpected field",
            "{\"plan\":\"x\",\"plan\":\"hidden\"}|malformed JSON or duplicate field"})
    void recordsOnlyTheContractFailure(String payload,String detail) {
        respond(payload);
        var failure = assertThrows(IllegalArgumentException.class, () -> WebsiteBrief.ask(ai,role,"Design","Request","plan"));
        assertEquals("Invalid architecture response ("+detail+").",failure.getMessage());
    }
}
