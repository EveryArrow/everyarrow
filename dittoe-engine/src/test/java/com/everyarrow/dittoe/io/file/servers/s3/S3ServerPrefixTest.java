package com.everyarrow.dittoe.io.file.servers.s3;

import com.everyarrow.dittoe.pipelines.execution.abstraction.ExecutionException;
import org.everyarrow.dittoe.schema.Resource;
import org.junit.jupiter.api.Test;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class S3ServerPrefixTest {
    @Test
    void normalizesConfiguredPrefix() throws Exception {
        assertNull(S3Server.normalizeObjectPrefix(Map.of()));
        assertNull(S3Server.normalizeObjectPrefix(Map.of("s3Prefix", "  ")));
        assertEquals(
                "everyarrow-demo/release-0-6-1/",
                S3Server.normalizeObjectPrefix(Map.of("s3Prefix", " everyarrow-demo/release-0-6-1 ")));
        assertEquals(
                "everyarrow-demo/release-0-6-1/",
                S3Server.normalizeObjectPrefix(Map.of("s3Prefix", "everyarrow-demo/release-0-6-1/")));
    }

    @Test
    void rejectsUnsafeOrAmbiguousPrefixSyntax() {
        for (String prefix : List.of("/absolute", "one//two", "one/../two", "one/./two", "one\\two")) {
            assertThrows(
                    ExecutionException.class,
                    () -> S3Server.normalizeObjectPrefix(Map.of("s3Prefix", prefix)),
                    prefix);
        }
    }

    @Test
    void keepsPrefixOnPaginatedListRequest() {
        ListObjectsV2Request request = S3Server.buildListRequest(
                "demo-bucket",
                "everyarrow-demo/release-0-6-1/",
                "next-page");

        assertEquals("demo-bucket", request.bucket());
        assertEquals("everyarrow-demo/release-0-6-1/", request.prefix());
        assertEquals("next-page", request.continuationToken());
    }

    @Test
    void rejectsDuplicateBasenamesInsideNamespace() {
        Resource first = new Resource();
        first.setResourceName("customer.csv");
        Resource duplicate = new Resource();
        duplicate.setResourceName("customer.csv");

        ExecutionException error = assertThrows(
                ExecutionException.class,
                () -> S3Server.assertUniqueResourceNames(
                        List.of(first, duplicate),
                        "everyarrow-demo/release-0-6-1/"));

        assertTrue(error.getMessage().contains("customer.csv"));
    }
}
