/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.llm.openai;

import com.everyarrow.utilities.llm.AIClientException;
import com.everyarrow.utilities.llm.AIRequest;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenAIClientTest {

    private static final String TEST_SCHEMA_NAME = "test_result";
    private static final String TEST_JSON_SCHEMA = """
            {
              "type": "object",
              "additionalProperties": false,
              "required": ["value"],
              "properties": {
                "value": { "type": "string" }
              }
            }
            """;

    private final OpenAIClient client = new OpenAIClient("test-key");

    @Test
    void usesTwoMinuteDefaultAndRejectsInvalidConfiguration() {
        assertEquals(Duration.ofMinutes(2), OpenAIClient.DEFAULT_TIMEOUT);
        assertThrows(IllegalArgumentException.class,
                () -> new OpenAIClient("test-key", Duration.ZERO));
        assertThrows(IllegalArgumentException.class,
                () -> new OpenAIClient("  "));
    }

    @Test
    void buildsLegacyPromptAsSingleUserMessage() throws AIClientException {
        AIRequest request = new AIRequest("gpt-4.1-mini", "Legacy prompt content.");

        JsonObject body = client.buildRequestBody(request);
        JsonArray messages = body.getAsJsonArray("messages");

        assertEquals("gpt-4.1-mini", body.get("model").getAsString());
        assertEquals(1, messages.size());
        assertEquals("user", messages.get(0).getAsJsonObject().get("role").getAsString());
        assertEquals("Legacy prompt content.",
                messages.get(0).getAsJsonObject().get("content").getAsString());
        assertFalse(body.has("temperature"));
        assertFalse(body.has("response_format"));
    }

    @Test
    void buildsSystemUserTemperatureAndStructuredSchema() throws AIClientException {
        AIRequest request = AIRequest.builder("gpt-4.1-mini")
                .systemPrompt("Use the EveryArrow rubric.")
                .userPrompt("Lead 1: Jane Smith | VP Growth | Acme")
                .responseSchemaName(TEST_SCHEMA_NAME)
                .responseJsonSchema(TEST_JSON_SCHEMA)
                .temperature(0.2d)
                .build();

        JsonObject body = client.buildRequestBody(request);
        JsonArray messages = body.getAsJsonArray("messages");
        JsonObject responseFormat = body.getAsJsonObject("response_format");
        JsonObject jsonSchema = responseFormat.getAsJsonObject("json_schema");

        assertEquals(2, messages.size());
        assertEquals("system", messages.get(0).getAsJsonObject().get("role").getAsString());
        assertEquals("user", messages.get(1).getAsJsonObject().get("role").getAsString());
        assertEquals(0.2d, body.get("temperature").getAsDouble());
        assertEquals("json_schema", responseFormat.get("type").getAsString());
        assertEquals(TEST_SCHEMA_NAME, jsonSchema.get("name").getAsString());
        assertTrue(jsonSchema.get("strict").getAsBoolean());
        assertEquals("object", jsonSchema.getAsJsonObject("schema").get("type").getAsString());
    }

    @Test
    void preservesProviderResponseAndExtractsContentAndUsage() throws AIClientException {
        JsonObject response = client.parseResponse(200, """
                {
                  "choices": [{"index": 0, "message": {"content": "{\\"value\\":\\"yes\\"}"}}],
                  "usage": {"prompt_tokens": 120, "completion_tokens": 30, "total_tokens": 150}
                }
                """);

        assertEquals(List.of("{\"value\":\"yes\"}"), client.getContent(response));
        JsonObject usage = response.getAsJsonObject("usage");
        assertEquals(120, usage.get("prompt_tokens").getAsLong());
        assertEquals(30, usage.get("completion_tokens").getAsLong());
        assertEquals(150, usage.get("total_tokens").getAsLong());
    }

    @Test
    void surfacesProviderErrorsWithoutHidingTheReason() {
        AIClientException exception = assertThrows(AIClientException.class,
                () -> client.parseResponse(400, """
                        {"error":{"message":"Unsupported parameter: temperature"}}
                        """));

        assertEquals(
                "OpenAI API returned HTTP 400: Unsupported parameter: temperature",
                exception.getMessage());
    }
}
