package com.everyarrow.eventengine.boot;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

import org.junit.jupiter.api.Test;

class AwsSsoRuntimeContractTest {

    @Test
    void includesTheAwsSsoProfileCredentialsProvider() {
        assertDoesNotThrow(() -> Class.forName(
                "software.amazon.awssdk.services.sso.auth.SsoProfileCredentialsProviderFactory"));
    }
}
