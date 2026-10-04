/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.llm;

import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.llm.gemini.GeminiClient;
import com.everyarrow.utilities.llm.openai.OpenAIClient;

import java.util.Locale;

/**
 * Resolves a provider-neutral AI client from explicit configuration.
 *
 * <p>A named use case uses {@code EA_AI_<USE_CASE>_PROVIDER}; it falls back to
 * {@code EA_AI_PROVIDER}. Credentials are provider-owned and are read from
 * {@code EA_OPENAI_API_KEY} or {@code EA_GEMINI_API_KEY}. Values are resolved
 * through {@link Environment}, including encrypted environment values.</p>
 */
public final class AIClientFactory {
    private static final String PROVIDER_PREFIX = "EA_AI_";
    private static final String PROVIDER_SUFFIX = "_PROVIDER";
    private static final String DEFAULT_PROVIDER_KEY = "EA_AI_PROVIDER";

    private AIClientFactory() {
    }

    public static AIClient fromEnvironment(String useCase) {
        Environment environment = Environment.getInstance();
        String configuredProvider = environment.get(providerKey(useCase), environment.get(DEFAULT_PROVIDER_KEY));
        if (configuredProvider == null || configuredProvider.isBlank()) {
            throw new IllegalStateException("No AI provider is configured for use case: " + useCase);
        }

        AIProvider provider = AIProvider.parse(configuredProvider);
        return create(provider, environment.require(apiKeyName(provider)));
    }

    public static AIClient create(AIProvider provider, String apiKey) {
        if (provider == null) {
            throw new IllegalArgumentException("AI provider must not be null");
        }

        return switch (provider) {
            case OPENAI -> new OpenAIClient(apiKey);
            case GEMINI -> new GeminiClient(apiKey);
        };
    }

    static String providerKey(String useCase) {
        if (useCase == null || useCase.isBlank()) {
            return DEFAULT_PROVIDER_KEY;
        }
        String normalized = useCase.trim()
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^A-Z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        if (normalized.isBlank()) {
            throw new IllegalArgumentException("AI use case must include letters or digits");
        }
        return PROVIDER_PREFIX + normalized + PROVIDER_SUFFIX;
    }

    private static String apiKeyName(AIProvider provider) {
        return switch (provider) {
            case OPENAI -> "EA_OPENAI_API_KEY";
            case GEMINI -> "EA_GEMINI_API_KEY";
        };
    }
}
