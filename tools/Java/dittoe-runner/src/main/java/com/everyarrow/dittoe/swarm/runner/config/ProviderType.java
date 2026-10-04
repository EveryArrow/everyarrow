package com.everyarrow.dittoe.swarm.runner.config;

/**
 * Enum representing DITTOE runner providers.
 */
public enum ProviderType {
    EC2,    // Amazon EC2 runner
    AZURE,  // Microsoft Azure
    GCP,    // Google Cloud Platform
    DOCKER  // Pre-created Docker runner pool
}
