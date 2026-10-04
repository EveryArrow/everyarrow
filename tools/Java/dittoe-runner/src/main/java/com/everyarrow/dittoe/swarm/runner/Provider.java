package com.everyarrow.dittoe.swarm.runner;


import com.everyarrow.dittoe.swarm.runner.manager.storage.StorageManager;

public interface Provider {
    String getInstanceId();

    StorageManager getStorageManager();
}