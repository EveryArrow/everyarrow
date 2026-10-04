package com.everyarrow.dittoe.swarm.runner.config;

import com.google.gson.annotations.SerializedName;
import software.amazon.awssdk.regions.Region;

public class AwsConfig {
    @SerializedName("regionName")
    private String regionName;
    
    @SerializedName("s3BucketName")
    private String s3BucketName;

    public Region getRegion() {
        return Region.of(regionName);
    }

    public String getS3BucketName() {
        return s3BucketName;
    }
}
