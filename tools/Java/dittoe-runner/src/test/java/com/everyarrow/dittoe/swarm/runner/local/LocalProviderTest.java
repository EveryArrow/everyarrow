package com.everyarrow.dittoe.swarm.runner.local;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

class LocalProviderTest {
    @Test
    void exposesStableIdentityAndLocalStorage() {
        LocalProvider provider = new LocalProvider("local-runner-1");

        assertEquals("local-runner-1", provider.getInstanceId());
        assertNotNull(provider.getStorageManager());
        provider.getStorageManager().uploadFiles(Map.of());
    }
}
