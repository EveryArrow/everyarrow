package com.everyarrow.dittoe.io.file.servers.s3;

import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsSessionCredentials;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

class S3ServerCredentialsTest {

    @Test
    void preservesBasicCredentialsWhenNoSessionTokenIsSupplied() throws Exception {
        var credentials = S3Server.resolveCredentials(Map.of(
                "s3AccessKey", "test-access",
                "s3SecretKey", "test-secret"));

        assertInstanceOf(AwsBasicCredentials.class, credentials);
        assertEquals("test-access", credentials.accessKeyId());
        assertEquals("test-secret", credentials.secretAccessKey());
    }

    @Test
    void usesSessionCredentialsWhenTokenIsSupplied() throws Exception {
        var credentials = S3Server.resolveCredentials(Map.of(
                "s3AccessKey", "test-access",
                "s3SecretKey", "test-secret",
                "s3SessionToken", "test-session"));

        var session = assertInstanceOf(AwsSessionCredentials.class, credentials);
        assertEquals("test-access", session.accessKeyId());
        assertEquals("test-secret", session.secretAccessKey());
        assertEquals("test-session", session.sessionToken());
    }

    @Test
    void rejectsPartialCredentialsWithoutIncludingValuesInTheError() {
        var error = assertThrows(
                ExecutionException.class,
                () -> S3Server.resolveCredentials(Map.of(
                        "s3AccessKey", "must-not-appear")));

        assertEquals(
                "Missing required S3 credentials. Please set s3AccessKey and s3SecretKey.",
                error.getMessage());
    }
}
