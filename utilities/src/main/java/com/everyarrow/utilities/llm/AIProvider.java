/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.llm;

import java.util.Locale;

/** Supported hosted AI providers for the shared Utilities contract. */
public enum AIProvider {
    OPENAI,
    GEMINI;

    public static AIProvider parse(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("AI provider must not be blank");
        }

        try {
            return valueOf(value.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported AI provider: " + value, ex);
        }
    }
}
