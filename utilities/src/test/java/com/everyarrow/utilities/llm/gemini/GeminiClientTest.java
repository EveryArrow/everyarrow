/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.llm.gemini;

import com.everyarrow.utilities.llm.AIClientException;
import com.everyarrow.utilities.llm.AIRequest;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeminiClientTest {
    private final GeminiClient client = new GeminiClient("test-key");

    @Test
    void buildsSystemUserAndStructuredOutputRequest() throws AIClientException {
        AIRequest request = AIRequest.builder("gemini-2.5-flash")
                .systemPrompt("Return a score.")
                .userPrompt("Candidate details")
                .responseJsonSchema("{\"type\":\"object\",\"properties\":{\"score\":{\"type\":\"integer\"}}}")
                .temperature(0.2d)
                .build();

        JsonObject body = client.buildRequestBody(request);

        assertEquals("Return a score.", body.getAsJsonObject("systemInstruction")
                .getAsJsonArray("parts").get(0).getAsJsonObject().get("text").getAsString());
        JsonArray contents = body.getAsJsonArray("contents");
        assertEquals("user", contents.get(0).getAsJsonObject().get("role").getAsString());
        assertEquals("Candidate details", contents.get(0).getAsJsonObject()
                .getAsJsonArray("parts").get(0).getAsJsonObject().get("text").getAsString());
        JsonObject config = body.getAsJsonObject("generationConfig");
        assertEquals("application/json", config.get("responseMimeType").getAsString());
        assertEquals("object", config.getAsJsonObject("responseJsonSchema").get("type").getAsString());
        assertEquals(0.2d, config.get("temperature").getAsDouble());
    }

    @Test
    void extractsTextAndNormalizesUsageWithoutDiscardingRawMetadata() throws AIClientException {
        JsonObject response = client.parseResponse(200, """
                {
                  "candidates": [{"content": {"parts": [{"text": "{\\"score\\": 8}"}]}}],
                  "usageMetadata": {"promptTokenCount": 12, "candidatesTokenCount": 7, "totalTokenCount": 19}
                }
                """);

        assertEquals(List.of("{\"score\": 8}"), client.getContent(response));
        assertTrue(response.has("usageMetadata"));
        assertEquals(12, response.getAsJsonObject("usage").get("prompt_tokens").getAsInt());
        assertEquals(7, response.getAsJsonObject("usage").get("completion_tokens").getAsInt());
        assertEquals(19, response.getAsJsonObject("usage").get("total_tokens").getAsInt());
    }

    @Test
    void rejectsMalformedResponseAndProviderFailures() {
        assertThrows(AIClientException.class, () -> client.parseResponse(200, "not-json"));

        AIClientException exception = assertThrows(AIClientException.class,
                () -> client.parseResponse(429, "{\"error\":{\"message\":\"Quota exhausted\"}}"));
        assertEquals("Gemini API returned HTTP 429: Quota exhausted", exception.getMessage());
    }

    @Test
    void rejectsInvalidConfigurationAndModels() {
        assertThrows(IllegalArgumentException.class, () -> new GeminiClient("", Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> new GeminiClient("key", Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> client.callApi(new AIRequest("gemini/unsafe", "prompt")));
    }
}
