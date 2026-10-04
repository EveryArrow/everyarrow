package com.everyarrow.eventengine.plugins.foundry.processors;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FoundryProjectIdentityTest {

    @Test
    void reusesCanonicalPlatformProjectWhenScopeIsSupplied() {
        FoundryEventHandler.ProjectIdentity identity =
                FoundryEventHandler.projectIdentity(" 94cbc4b8-eb6b-48a0-a04b-b7c94be656a5 ");

        assertEquals("94cbc4b8-eb6b-48a0-a04b-b7c94be656a5", identity.projectId());
        assertFalse(identity.createsRoot());
    }

    @Test
    void createsAPlatformProjectOnlyForAnExplicitlyGlobalRequest() {
        FoundryEventHandler.ProjectIdentity first = FoundryEventHandler.projectIdentity(null);
        FoundryEventHandler.ProjectIdentity second = FoundryEventHandler.projectIdentity(" ");

        assertTrue(first.createsRoot());
        assertTrue(second.createsRoot());
        UUID.fromString(first.projectId());
        UUID.fromString(second.projectId());
        assertNotEquals(first.projectId(), second.projectId());
    }
}
