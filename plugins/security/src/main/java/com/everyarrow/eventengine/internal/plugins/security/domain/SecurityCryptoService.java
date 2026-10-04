/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Business Source License 1.1.
 * Use is subject to the LICENSE file, including
 * production, SaaS, and AI restrictions.
 */

package com.everyarrow.eventengine.internal.plugins.security.domain;

import com.everyarrow.utilities.security.HashUtils;

import java.security.SecureRandom;
import java.util.Base64;
import java.util.function.Supplier;

public class SecurityCryptoService {

    private static final int API_KEY_BYTES = 48;
    private static final int API_KEY_PREFIX_LENGTH = 16;
    private static final SecureRandom RANDOM = new SecureRandom();

    public SecurityCryptoService() {
        this(null);
    }

    public SecurityCryptoService(Supplier<String> ignored) {
        // Compatibility constructor for tests and older callers; API key encryption is no longer used.
    }

    public String hash(String value) {
        return HashUtils.sha256(value);
    }

    public String generateApiKey() {
        byte[] bytes = new byte[API_KEY_BYTES];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public String prefix(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("API key is required");
        }
        return value.substring(0, Math.min(API_KEY_PREFIX_LENGTH, value.length()));
    }

}
