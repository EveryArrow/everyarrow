/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.llm.openai;

import com.everyarrow.utilities.llm.AIClient;
import com.everyarrow.utilities.llm.AIClientException;
import com.everyarrow.utilities.llm.AIRequest;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * OpenAI chat-completions client implemented with the Java 21 HTTP client.
 *
 * <p>The public EveryArrow AI contract intentionally does not expose provider
 * SDK types. Keeping the transport Java-only also prevents a provider SDK's
 * runtime dependencies from leaking across Event Manager plugin classloaders.</p>
 */
public class OpenAIClient extends AIClient {
    private static final URI CHAT_COMPLETIONS_URI =
            URI.create("https://api.openai.com/v1/chat/completions");
    private static final String DEFAULT_RESPONSE_SCHEMA_NAME = "structured_response";
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);

    private final HttpClient httpClient;
    private final Duration timeout;

    /**
     * Constructs an OpenAI client with the default two-minute timeout.
     *
     * @param apiKey OpenAI API key
     */
    public OpenAIClient(String apiKey) {
        this(apiKey, DEFAULT_TIMEOUT);
    }

    public OpenAIClient(String apiKey, Duration timeout) {
        super(requireApiKey(apiKey));
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        this.timeout = timeout;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(timeout)
                .build();
    }

    @Override
    public JsonObject callApi(AIRequest request) throws AIClientException {
        JsonObject requestBody = buildRequestBody(request);
        HttpRequest httpRequest = HttpRequest.newBuilder(CHAT_COMPLETIONS_URI)
                .timeout(timeout)
                .header("Authorization", "Bearer " + apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(
                    httpRequest,
                    HttpResponse.BodyHandlers.ofString());
            return parseResponse(response.statusCode(), response.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AIClientException("OpenAI API request was interrupted.", ex);
        } catch (IOException ex) {
            throw new AIClientException("Error communicating with OpenAI API.", ex);
        }
    }

    JsonObject buildRequestBody(AIRequest request) throws AIClientException {
        validateRequest(request);

        JsonObject body = new JsonObject();
        body.addProperty("model", request.getModel());

        JsonArray messages = new JsonArray();
        if (request.hasSystemPrompt()) {
            messages.add(message("system", request.getSystemPrompt()));
        }
        messages.add(message("user", request.getUserPrompt()));
        body.add("messages", messages);

        if (request.getTemperature() != null) {
            body.addProperty("temperature", request.getTemperature());
        }
        if (request.hasStructuredResponseSchema()) {
            body.add("response_format", buildResponseFormat(request));
        }
        return body;
    }

    JsonObject parseResponse(int statusCode, String responseBody) throws AIClientException {
        JsonObject response = parseJsonObject(responseBody, "OpenAI API response was not valid JSON.");
        if (statusCode < 200 || statusCode >= 300) {
            throw new AIClientException(buildProviderError(statusCode, response));
        }
        return response;
    }

    @Override
    public List<String> getContent(JsonObject response) throws AIClientException {
        List<String> contents = new ArrayList<>();

        if (response == null || !response.has("choices") || !response.get("choices").isJsonArray()) {
            throw new AIClientException("Choices not found in response.");
        }

        JsonArray choices = response.getAsJsonArray("choices");
        for (JsonElement choiceElement : choices) {
            JsonObject choice = choiceElement.getAsJsonObject();
            if (!choice.has("message") || !choice.get("message").isJsonObject()) {
                throw new AIClientException("Message not found in choice.");
            }
            JsonObject message = choice.getAsJsonObject("message");
            if (!message.has("content") || message.get("content").isJsonNull()) {
                throw new AIClientException("Content not found in message.");
            }
            contents.add(message.get("content").getAsString());
        }
        return contents;
    }

    private JsonObject buildResponseFormat(AIRequest request) throws AIClientException {
        JsonObject schema = parseJsonObject(
                request.getResponseJsonSchema(),
                "Response JSON schema must be valid JSON.");

        JsonObject jsonSchema = new JsonObject();
        jsonSchema.addProperty("name", resolveResponseSchemaName(request));
        jsonSchema.addProperty("strict", true);
        jsonSchema.add("schema", schema);

        JsonObject responseFormat = new JsonObject();
        responseFormat.addProperty("type", "json_schema");
        responseFormat.add("json_schema", jsonSchema);
        return responseFormat;
    }

    private JsonObject parseJsonObject(String json, String failureMessage) throws AIClientException {
        try {
            JsonElement parsed = JsonParser.parseString(json == null ? "" : json);
            if (!parsed.isJsonObject()) {
                throw new AIClientException(failureMessage);
            }
            return parsed.getAsJsonObject();
        } catch (AIClientException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AIClientException(failureMessage, ex);
        }
    }

    private String buildProviderError(int statusCode, JsonObject response) {
        String providerMessage = null;
        if (response.has("error") && response.get("error").isJsonObject()) {
            JsonObject error = response.getAsJsonObject("error");
            if (error.has("message") && !error.get("message").isJsonNull()) {
                providerMessage = error.get("message").getAsString();
            }
        }
        if (providerMessage == null || providerMessage.isBlank()) {
            return "OpenAI API returned HTTP " + statusCode + ".";
        }
        return "OpenAI API returned HTTP " + statusCode + ": " + providerMessage;
    }

    private JsonObject message(String role, String content) {
        JsonObject message = new JsonObject();
        message.addProperty("role", role);
        message.addProperty("content", content);
        return message;
    }

    private void validateRequest(AIRequest request) throws AIClientException {
        if (request == null) {
            throw new AIClientException("AI request cannot be null.");
        }
        if (request.getModel() == null || request.getModel().isBlank()) {
            throw new AIClientException("Model cannot be null or empty.");
        }
        if (request.getUserPrompt() == null || request.getUserPrompt().isBlank()) {
            throw new AIClientException("User prompt cannot be null or empty.");
        }
    }

    private String resolveResponseSchemaName(AIRequest request) {
        if (request.getResponseSchemaName() == null || request.getResponseSchemaName().isBlank()) {
            return DEFAULT_RESPONSE_SCHEMA_NAME;
        }
        return request.getResponseSchemaName();
    }

    private static String requireApiKey(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("apiKey must not be blank");
        }
        return apiKey.trim();
    }
}
