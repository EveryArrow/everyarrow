package com.everyarrow.dittoe.swarm.runner.local;

import com.everyarrow.dittoe.swarm.runner.Provider;
import com.everyarrow.dittoe.swarm.runner.manager.storage.StorageManager;

/**
 * Stable identity for a runner hosted in the local Docker stack.
 */
public final class LocalProvider implements Provider {
    private final String instanceId;

    public LocalProvider(String instanceId) {
        this.instanceId = instanceId;
    }

    @Override
    public String getInstanceId() {
        return instanceId;
    }

    @Override
    public StorageManager getStorageManager() {
        return files -> {
            // Local runner artifacts already live in the shared workspace.
        };
    }
}
