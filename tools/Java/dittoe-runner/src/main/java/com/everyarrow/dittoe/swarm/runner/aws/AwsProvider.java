package com.everyarrow.dittoe.swarm.runner.aws;

import com.everyarrow.dittoe.swarm.runner.Provider;
import com.everyarrow.dittoe.swarm.runner.aws.s3.S3StorageManager;
import com.everyarrow.dittoe.swarm.runner.config.AwsConfig;
import com.everyarrow.dittoe.swarm.runner.manager.storage.StorageManager;
import software.amazon.awssdk.regions.internal.util.EC2MetadataUtils;

public class AwsProvider implements Provider {
    private final S3StorageManager s3StorageManager;

    public AwsProvider(AwsConfig awsConfig) {
        this.s3StorageManager = new S3StorageManager(awsConfig);
    }

    @Override
    public String getInstanceId() {
        return EC2MetadataUtils.getInstanceId();
    }

    @Override
    public StorageManager getStorageManager() {
        return s3StorageManager;
    }
}
