/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.templates;

import com.everyarrow.utilities.llm.AIClientException;
import com.everyarrow.utilities.llm.AIClient;
import com.everyarrow.utilities.llm.AIRequest;
import com.everyarrow.utilities.llm.StructuredAIResultParser;
import com.everyarrow.utilities.llm.openai.OpenAIClient;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.util.List;

/**
 * Structured prompt provider backed by OpenAI and JSON parsing.
 */
public class OpenAIStructuredProvider implements StructuredPromptProvider {
    private final AIRequest request;
    private final AIClient aiClient;
    private final StructuredAIResultParser structuredAIResultParser;

    public OpenAIStructuredProvider(AIRequest request, OpenAIClient openAIClient) {
        this(request, (AIClient) openAIClient, new StructuredAIResultParser());
    }

    public OpenAIStructuredProvider(AIRequest request,
                                    OpenAIClient openAIClient,
                                    StructuredAIResultParser structuredAIResultParser) {
        this(request, (AIClient) openAIClient, structuredAIResultParser);
    }

    public OpenAIStructuredProvider(AIRequest request, AIClient aiClient) {
        this(request, aiClient, new StructuredAIResultParser());
    }

    public OpenAIStructuredProvider(AIRequest request,
                                    AIClient aiClient,
                                    StructuredAIResultParser structuredAIResultParser) {
        this.request = request;
        this.aiClient = aiClient;
        this.structuredAIResultParser = structuredAIResultParser;
    }

    @Override
    public JsonObject getStructuredPromptResponse() throws AIClientException {
        List<String> contents;
        try {
            JsonObject response = aiClient.callApi(request);
            contents = aiClient.getContent(response);
        } catch (IOException ex) {
            throw new AIClientException("Error communicating with AI provider.", ex);
        }

        if (contents.isEmpty()) {
            throw new AIClientException("No structured content received from OpenAI API.");
        }

        return structuredAIResultParser.parse(contents.getFirst(), request.getResponseJsonSchema());
    }
}
