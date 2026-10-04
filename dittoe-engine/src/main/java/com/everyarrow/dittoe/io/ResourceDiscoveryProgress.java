package com.everyarrow.dittoe.io;

/** Observed catalog work. The total is unknown until enumeration completes. */
public record ResourceDiscoveryProgress(String message, int discoveredCount) {
    public ResourceDiscoveryProgress {
        if (message == null || discoveredCount < 0) throw new IllegalArgumentException("Invalid discovery progress");
    }
}
