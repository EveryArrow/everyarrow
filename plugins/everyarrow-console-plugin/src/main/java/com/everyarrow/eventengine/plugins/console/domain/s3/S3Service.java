package com.everyarrow.eventengine.plugins.console.domain.s3;

import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.GetObjectPresignRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * S3Service retrieves pipeline logs and error files from Amazon S3.
 * For logs, it uses S3_PIPELINE_LOGS_BUCKET_ENDPOINT bucket.
 * For error files, it uses S3_PIPELINE_ERROR_FILES_BUCKET_NAME bucket.
 * The log object key is assumed to be "logs/{pipelineMetadataId}/{pipelineMetadataId}-{pipelineExecutionId}.log".
 * The error file object key is assumed to be "errors/{pipelineMetadataId}/{pipelineMetadataId}-{pipelineExecutionId}.csv".
 */
public class S3Service implements AutoCloseable {
    private static final Logger logger = LoggerFactory.getLogger(S3Service.class);
    private final S3Client s3Client;
    private final S3Presigner s3Presigner;
    private final String logsBucketName;
    private final String errorFilesBucketName;

    public S3Service() {
        String regionEnv = Environment.getInstance().get("AWS_REGION");
        this.logsBucketName = Environment.getInstance().get("S3_PIPELINE_LOGS_BUCKET_ENDPOINT");
        this.errorFilesBucketName = Environment.getInstance().get("S3_PIPELINE_ERROR_FILES_BUCKET_NAME");
        Region region = Region.of(regionEnv);
        
        this.s3Client = S3Client.builder()
                .region(region)
                .build();
                
        this.s3Presigner = S3Presigner.builder()
                .region(region)
                .build();
    }
    
    /**
     * Closes the S3Client and S3Presigner to release resources.
     */
    @Override
    public void close() {
        try {
            if (s3Client != null) {
                s3Client.close();
            }
            if (s3Presigner != null) {
                s3Presigner.close();
            }
        } catch (Exception e) {
            logger.warn("Error closing S3 resources: {}", e.getMessage(), e);
        }
    }

    /**
     * Retrieves log lines from S3 for the given pipelineExecutionId.
     * Uses the S3_PIPELINE_LOGS_BUCKET_ENDPOINT bucket.
     *
     * @param pipelineMetadataId  the pipeline metadata identifier.
     * @param pipelineExecutionId the pipeline execution identifier.
     * @return a list of log lines; an empty list if retrieval fails.
     */
    public List<String> retrieveLogs(String pipelineMetadataId, String pipelineExecutionId) {
        String objectKey = "logs/%s/%s-%s.log".formatted(pipelineMetadataId, pipelineMetadataId, pipelineExecutionId);
        try {
            GetObjectRequest request = GetObjectRequest.builder()
                    .bucket(logsBucketName)
                    .key(objectKey)
                    .build();
            InputStream s3Stream = s3Client.getObject(request);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(s3Stream))) {
                return reader.lines().collect(Collectors.toList());
            }
        } catch (NoSuchKeyException e) {
            logger.info("No log file found for key: {}", objectKey);
            return new ArrayList<>();
        } catch (Exception e) {
            logger.error("Error retrieving logs from S3 for key {}: {}", objectKey, e.getMessage(), e);
            return new ArrayList<>();
        }
    }
    
    /**
     * Generates a presigned URL for accessing the error CSV file in S3.
     * Uses the S3_PIPELINE_ERROR_FILES_BUCKET_NAME bucket.
     * The URL will expire after a specified duration.
     *
     * @param pipelineMetadataId  the pipeline metadata identifier.
     * @param pipelineExecutionId the pipeline execution identifier.
     * @return a presigned URL as a string; null if the file doesn't exist or an error occurs.
     */
    public String generateErrorsPresignedUrl(String pipelineMetadataId, String pipelineExecutionId) {
        String objectKey = "errors/%s/%s-%s.csv".formatted(pipelineMetadataId, pipelineMetadataId, pipelineExecutionId);
        
        try {
            // First check if the object exists to avoid generating URLs for non-existent files
            GetObjectRequest getObjectRequest = GetObjectRequest.builder()
                    .bucket(errorFilesBucketName)
                    .key(objectKey)
                    .build();
            
            try {
                // Just check if the object exists, don't actually retrieve it
                s3Client.headObject(builder -> builder.bucket(errorFilesBucketName).key(objectKey));
            } catch (NoSuchKeyException e) {
                logger.info("No error file found for key: {}", objectKey);
                return null;
            }
            
            // Generate presigned URL with 15 minutes expiration
            GetObjectPresignRequest presignRequest = GetObjectPresignRequest.builder()
                    .signatureDuration(Duration.ofMinutes(15))
                    .getObjectRequest(getObjectRequest)
                    .build();
            
            PresignedGetObjectRequest presignedRequest = s3Presigner.presignGetObject(presignRequest);
            String presignedUrl = presignedRequest.url().toString();
            
            logger.info("Generated presigned URL for error file: {}", objectKey);
            return presignedUrl;
            
        } catch (Exception e) {
            logger.error("Error generating presigned URL for key {}: {}", objectKey, e.getMessage(), e);
            return null;
        }
    }
}
