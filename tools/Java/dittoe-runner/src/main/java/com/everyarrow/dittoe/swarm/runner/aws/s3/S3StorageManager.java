package com.everyarrow.dittoe.swarm.runner.aws.s3;

import com.everyarrow.dittoe.swarm.runner.config.AwsConfig;
import com.everyarrow.dittoe.swarm.runner.manager.storage.StorageManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

import java.io.File;
import java.util.Map;

public class S3StorageManager implements StorageManager {
    private static final Logger logger = LoggerFactory.getLogger(S3StorageManager.class);
    private final String bucketName;
    private final S3Client s3Client;

    public S3StorageManager(AwsConfig awsConfig) {
        logger.debug("Entering S3StorageManager constructor with AwsConfig: {}", awsConfig);
        this.bucketName = awsConfig.getS3BucketName();
        logger.debug("Configured bucketName={}", this.bucketName);
        this.s3Client = S3Client.builder().region(awsConfig.getRegion()).build();
        logger.info("Initialized S3Client for region {}", awsConfig.getRegion());
        logger.debug("Exiting S3StorageManager constructor");
    }

    public String getBucketName() {
        return bucketName;
    }

    public S3Client getS3Client() {
        return s3Client;
    }

    @Override
    public void uploadFiles(Map<String, String> files) {
        logger.debug("Entering uploadFiles() with {} file(s) to upload", files.size());
        for (Map.Entry<String, String> entry : files.entrySet()) {
            String s3Key = entry.getKey();
            String localFilePath = entry.getValue();
            logger.debug("Preparing to upload localFilePath='{}' to s3Key='{}'", localFilePath, s3Key);

            File file = new File(localFilePath);
            if (file.exists() && file.isFile()) {
                try {
                    s3Client.putObject(b -> b.bucket(bucketName).key(s3Key), RequestBody.fromFile(file));
                    logger.debug("Successfully uploaded '{}' to bucket '{}' with key '{}'", localFilePath, bucketName, s3Key);
                } catch (Exception e) {
                    logger.error("Failed to upload file '{}': {}", localFilePath, e.getMessage(), e);
                }
            } else {
                logger.warn("Local file not found or invalid: '{}'", localFilePath);
            }
        }
        logger.debug("Exiting uploadFiles()");
    }
}
