/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.llm;

import com.everyarrow.utilities.llm.gemini.GeminiClient;
import com.everyarrow.utilities.llm.openai.OpenAIClient;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class AIClientFactoryTest {

    @Test
    void createsSelectedProviderAndNormalizesUseCaseKey() {
        assertInstanceOf(GeminiClient.class, AIClientFactory.create(AIProvider.GEMINI, "key"));
        assertInstanceOf(OpenAIClient.class, AIClientFactory.create(AIProvider.OPENAI, "key"));
        assertEquals("EA_AI_JOB_RESPONSE_PROVIDER", AIClientFactory.providerKey("job response"));
    }

    @Test
    void rejectsUnsupportedProviderValues() {
        assertThrows(IllegalArgumentException.class, () -> AIProvider.parse("anthropic"));
        assertThrows(IllegalArgumentException.class, () -> AIClientFactory.create(null, "key"));
    }
}
