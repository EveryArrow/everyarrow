package com.everyarrow.eventengine.core.services.registry;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MetaDbConfigTest {

    @Test
    void loadsCanonicalDatabaseKeys() {
        Map<String, String> values = Map.of(
                "DB_HOST", "localhost",
                "DB_PORT", "15432",
                "DB_NAME", "EveryArrow",
                "DB_USERNAME", "ea_runtime",
                "DB_PASSWORD", "secret",
                "DB_SSL", "true"
        );

        MetaDbConfig config = MetaDbConfig.fromLookup(values::get).orElseThrow();

        assertEquals("localhost", config.host());
        assertEquals(15432, config.port());
        assertEquals("EveryArrow", config.database());
        assertEquals("ea_runtime", config.username());
        assertEquals("secret", config.password());
        assertTrue(config.ssl());
        assertFalse(config.allowRemotePlaintext());
    }

    @Test
    void supportsDbUserAsTheCanonicalUsernameAlias() {
        Map<String, String> values = Map.of(
                "DB_HOST", "127.0.0.1",
                "DB_NAME", "EveryArrow",
                "DB_USER", "ea_runtime",
                "DB_PASSWORD", "secret"
        );

        MetaDbConfig config = MetaDbConfig.fromLookup(values::get).orElseThrow();

        assertEquals("127.0.0.1", config.host());
        assertEquals(5432, config.port());
        assertEquals("EveryArrow", config.database());
        assertEquals("ea_runtime", config.username());
        assertFalse(config.ssl());
        assertFalse(config.allowRemotePlaintext());
    }

    @Test
    void returnsEmptyWhenRequiredValuesAreMissing() {
        Map<String, String> values = Map.of(
                "DB_HOST", "localhost",
                "DB_NAME", "EveryArrow"
        );

        assertTrue(MetaDbConfig.fromLookup(values::get).isEmpty());
    }

    @Test
    void requiresExplicitSslForNonLoopbackHost() {
        Map<String, String> values = Map.of(
                "DB_HOST", "db.internal",
                "DB_NAME", "EveryArrow",
                "DB_USERNAME", "ea_runtime",
                "DB_PASSWORD", "secret"
        );

        assertThrows(IllegalStateException.class, () -> MetaDbConfig.fromLookup(values::get));
    }

    @Test
    void allowsExplicitPlaintextOverrideForNonLoopbackHost() {
        Map<String, String> values = Map.of(
                "DB_HOST", "db.internal",
                "DB_NAME", "EveryArrow",
                "DB_USERNAME", "ea_runtime",
                "DB_PASSWORD", "secret",
                "DB_SSL", "false",
                "EA_ALLOW_PLAINTEXT_DB", "true"
        );

        MetaDbConfig config = MetaDbConfig.fromLookup(values::get).orElseThrow();

        assertFalse(config.ssl());
        assertTrue(config.allowRemotePlaintext());
    }
}
