package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.spi.model.ServiceCallResponse;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TapControllerHelperTest {

    @Test
    void rejectsSanitizedEngineErrorsInsteadOfReportingAccepted() {
        JsonObject body = new JsonObject();
        body.addProperty("error", "Internal server error");
        body.addProperty("correlationId", "dispatch-correlation");
        ServiceCallResponse response = ServiceCallResponse
                .ok("swarm.command.dispatch", body, 1L)
                .withHttpStatus(500);

        IllegalStateException error = assertThrows(
                IllegalStateException.class,
                () -> TapControllerHelper.requireSuccessfulDispatch(response));

        assertTrue(error.getMessage().contains("Internal server error"));
        assertTrue(error.getMessage().contains("dispatch-correlation"));
    }

    @Test
    void acceptsSuccessfulSwarmResponse() {
        JsonObject body = new JsonObject();
        body.addProperty("success", true);
        body.addProperty("status", "execution started");

        assertDoesNotThrow(() -> TapControllerHelper.requireSuccessfulDispatch(
                ServiceCallResponse.ok("swarm.command.dispatch", body, 1L)));
    }
}
