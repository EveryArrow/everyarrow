/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.templates;

import com.everyarrow.utilities.llm.AIClient;
import com.everyarrow.utilities.llm.AIClientException;
import com.everyarrow.utilities.llm.AIRequest;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ProviderNeutralPromptProviderTest {

    @Test
    void openAiNamedProviderAcceptsAnyAiClient() throws AIClientException {
        RecordingClient client = new RecordingClient("draft response");

        String response = new OpenAIProvider("prompt", client, "gemini-2.5-flash").getPromptResponse();

        assertEquals("draft response", response);
        assertEquals("gemini-2.5-flash", client.request.getModel());
    }

    @Test
    void structuredProviderValidatesProviderNeutralResponse() throws AIClientException {
        RecordingClient client = new RecordingClient("{\"score\": 9}");
        AIRequest request = AIRequest.builder("gemini-2.5-flash")
                .userPrompt("prompt")
                .responseJsonSchema("{\"type\":\"object\",\"required\":[\"score\"]}")
                .build();

        JsonObject response = new OpenAIStructuredProvider(request, client).getStructuredPromptResponse();

        assertEquals(9, response.get("score").getAsInt());
    }

    private static final class RecordingClient extends AIClient {
        private final String responseContent;
        private AIRequest request;

        private RecordingClient(String responseContent) {
            super("test-key");
            this.responseContent = responseContent;
        }

        @Override
        public JsonObject callApi(AIRequest request) {
            this.request = request;
            return new JsonObject();
        }

        @Override
        public List<String> getContent(JsonObject response) {
            return List.of(responseContent);
        }
    }
}
