/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.templates;

import com.everyarrow.utilities.llm.AIClient;
import com.everyarrow.utilities.llm.AIRequest;
import com.everyarrow.utilities.llm.openai.OpenAIClient;
import com.everyarrow.utilities.llm.AIClientException;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.List;

/**
 * An implementation of PromptProvider using OpenAI.
 */
public class OpenAIProvider implements PromptProvider {
    private final String prompt;
    private final AIClient aiClient;
    private final String model;

    /**
     * Constructs an OpenAIProvider with the specified prompt, OpenAIClient, and model.
     *
     * @param prompt       The prompt to send to the OpenAI API.
     * @param openAIClient The OpenAIClient instance to use for API calls.
     * @param model        The OpenAI model to use (e.g., "gpt-3.5-turbo").
     */
    public OpenAIProvider(String prompt, OpenAIClient openAIClient, String model) {
        this(prompt, (AIClient) openAIClient, model);
    }

    /**
     * Creates a provider-neutral prompt adapter. The OpenAI-named constructor
     * remains source-compatible for existing callers.
     */
    public OpenAIProvider(String prompt, AIClient aiClient, String model) {
        this.prompt = prompt;
        this.aiClient = aiClient;
        this.model = model;
    }

    @Override
    public String getPromptResponse() throws AIClientException {
        AIRequest aiRequest = new AIRequest(model, prompt);
        List<String> contents;
        try {
            JsonObject response = aiClient.callApi(aiRequest);
            contents = aiClient.getContent(response);
        } catch (IOException ex) {
            throw new AIClientException("Error communicating with AI provider.", ex);
        }
        if (!contents.isEmpty()) {
            return contents.getFirst();
        } else {
            throw new AIClientException("No content received from OpenAI API.");
        }
    }
}
