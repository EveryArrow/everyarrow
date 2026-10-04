/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.llm.gemini;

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

/** Gemini generate-content implementation of the provider-neutral AI contract. */
public final class GeminiClient extends AIClient {
    private static final String API_BASE = "https://generativelanguage.googleapis.com/v1beta/models/";
    public static final Duration DEFAULT_TIMEOUT = Duration.ofMinutes(2);

    private final HttpClient httpClient;
    private final Duration timeout;

    public GeminiClient(String apiKey) {
        this(apiKey, DEFAULT_TIMEOUT);
    }

    public GeminiClient(String apiKey, Duration timeout) {
        super(requireApiKey(apiKey));
        if (timeout == null || timeout.isZero() || timeout.isNegative()) {
            throw new IllegalArgumentException("timeout must be positive");
        }
        this.timeout = timeout;
        this.httpClient = HttpClient.newBuilder().connectTimeout(timeout).build();
    }

    @Override
    public JsonObject callApi(AIRequest request) throws AIClientException {
        JsonObject requestBody = buildRequestBody(request);
        HttpRequest httpRequest = HttpRequest.newBuilder(endpoint(request.getModel()))
                .timeout(timeout)
                .header("x-goog-api-key", apiKey)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(requestBody.toString()))
                .build();
        try {
            HttpResponse<String> response = httpClient.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            return parseResponse(response.statusCode(), response.body());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new AIClientException("Gemini API request was interrupted.", ex);
        } catch (IOException ex) {
            throw new AIClientException("Error communicating with Gemini API.", ex);
        }
    }

    JsonObject buildRequestBody(AIRequest request) throws AIClientException {
        validateRequest(request);
        JsonObject body = new JsonObject();
        if (request.hasSystemPrompt()) {
            body.add("systemInstruction", content(request.getSystemPrompt()));
        }
        JsonArray contents = new JsonArray();
        JsonObject userContent = content(request.getUserPrompt());
        userContent.addProperty("role", "user");
        contents.add(userContent);
        body.add("contents", contents);

        JsonObject generationConfig = new JsonObject();
        if (request.getTemperature() != null) {
            generationConfig.addProperty("temperature", request.getTemperature());
        }
        if (request.hasStructuredResponseSchema()) {
            generationConfig.addProperty("responseMimeType", "application/json");
            generationConfig.add("responseJsonSchema", parseJsonObject(
                    request.getResponseJsonSchema(), "Response JSON schema must be valid JSON."));
        }
        if (!generationConfig.isEmpty()) {
            body.add("generationConfig", generationConfig);
        }
        return body;
    }

    JsonObject parseResponse(int statusCode, String responseBody) throws AIClientException {
        JsonObject response = parseJsonObject(responseBody, "Gemini API response was not valid JSON.");
        if (statusCode < 200 || statusCode >= 300) {
            throw new AIClientException(providerError(statusCode, response));
        }
        normalizeUsage(response);
        return response;
    }

    @Override
    public List<String> getContent(JsonObject response) throws AIClientException {
        if (response == null || !response.has("candidates") || !response.get("candidates").isJsonArray()) {
            throw new AIClientException("Candidates not found in Gemini response.");
        }
        List<String> contents = new ArrayList<>();
        for (JsonElement candidateElement : response.getAsJsonArray("candidates")) {
            if (!candidateElement.isJsonObject()) {
                continue;
            }
            JsonObject candidate = candidateElement.getAsJsonObject();
            if (!candidate.has("content") || !candidate.get("content").isJsonObject()) {
                continue;
            }
            JsonObject content = candidate.getAsJsonObject("content");
            if (!content.has("parts") || !content.get("parts").isJsonArray()) {
                continue;
            }
            for (JsonElement partElement : content.getAsJsonArray("parts")) {
                if (partElement.isJsonObject() && partElement.getAsJsonObject().has("text")) {
                    contents.add(partElement.getAsJsonObject().get("text").getAsString());
                }
            }
        }
        if (contents.isEmpty()) {
            throw new AIClientException("Text content not found in Gemini response.");
        }
        return contents;
    }

    private URI endpoint(String model) {
        if (!model.matches("[A-Za-z0-9._-]+")) {
            throw new IllegalArgumentException("Gemini model contains unsupported characters");
        }
        return URI.create(API_BASE + model + ":generateContent");
    }

    private JsonObject content(String text) {
        JsonObject part = new JsonObject();
        part.addProperty("text", text);
        JsonArray parts = new JsonArray();
        parts.add(part);
        JsonObject content = new JsonObject();
        content.add("parts", parts);
        return content;
    }

    private void normalizeUsage(JsonObject response) {
        if (!response.has("usageMetadata") || !response.get("usageMetadata").isJsonObject()) {
            return;
        }
        JsonObject metadata = response.getAsJsonObject("usageMetadata");
        JsonObject usage = new JsonObject();
        copyUsage(metadata, usage, "promptTokenCount", "prompt_tokens");
        copyUsage(metadata, usage, "candidatesTokenCount", "completion_tokens");
        copyUsage(metadata, usage, "totalTokenCount", "total_tokens");
        response.add("usage", usage);
    }

    private void copyUsage(JsonObject source, JsonObject target, String sourceName, String targetName) {
        if (source.has(sourceName) && source.get(sourceName).isJsonPrimitive()) {
            target.add(targetName, source.get(sourceName));
        }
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

    private String providerError(int statusCode, JsonObject response) {
        if (response.has("error") && response.get("error").isJsonObject()) {
            JsonObject error = response.getAsJsonObject("error");
            if (error.has("message") && !error.get("message").isJsonNull()) {
                return "Gemini API returned HTTP " + statusCode + ": " + error.get("message").getAsString();
            }
        }
        return "Gemini API returned HTTP " + statusCode + ".";
    }

    private void validateRequest(AIRequest request) throws AIClientException {
        if (request == null || request.getModel() == null || request.getModel().isBlank()) {
            throw new AIClientException("Model cannot be null or empty.");
        }
        if (request.getUserPrompt() == null || request.getUserPrompt().isBlank()) {
            throw new AIClientException("User prompt cannot be null or empty.");
        }
    }

    private static String requireApiKey(String apiKey) {
        if (apiKey == null || apiKey.isBlank()) {
            throw new IllegalArgumentException("apiKey must not be blank");
        }
        return apiKey.trim();
    }
}
