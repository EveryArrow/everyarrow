package com.everyarrow.eventengine.plugins.foundry.domain;

import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ServerHelperTest {
    @Test
    void keepsConnectionIdentifiersVisibleWhileRedactingSecrets() {
        assertEquals(
                Set.of("password", "secret_access_key"),
                ServerHelper.fieldsToRedact(Set.of(
                        "host", "user", "username", "password", "secret_access_key")));
    }
}
