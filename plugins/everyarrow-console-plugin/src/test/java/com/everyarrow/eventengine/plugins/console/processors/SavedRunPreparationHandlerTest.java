package com.everyarrow.eventengine.plugins.console.processors;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.core.services.runtime.ServiceCallSource;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SavedRunPreparationHandlerTest {
    private final SavedRunPreparationHandler handler = new SavedRunPreparationHandler();

    @Test
    void rejectsCallsWithoutTrustedRuntimeMetadata() {
        ServiceCall call = new ServiceCall();
        call.setSource(ServiceCallSource.INTERNAL);
        assertThrows(SecurityAccessDeniedException.class, () -> handler.execute(call));
        assertThrows(SecurityAccessDeniedException.class,
                () -> handler.execute(new JsonObject(), "dittoe.run.prepare_saved", "INTERNAL"));
        call.putMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
        call.setSource(null);
        assertThrows(SecurityAccessDeniedException.class, () -> handler.execute(call));
    }

    @Test
    void missingMetadataCannotReturnSuccess() {
        ServiceCall call = trustedCall("{}");
        assertThrows(IllegalArgumentException.class, () -> handler.execute(call));
        call.setParams(JsonParser.parseString("{\"pipelineMetadataList\":[]}").getAsJsonObject());
        assertThrows(IllegalArgumentException.class, () -> handler.execute(call));
    }

    @Test
    void incompleteSourceBlocksValidationBeforeAnyConnectionIsOpened() {
        ServiceCall call = trustedCall("""
                {"pipelineMetadataList":[{"targetResourceToProcess":{
                  "resourceProperties":{"dataset":"invalid-name"},
                  "server":{"type":"API","connectionDetails":{"apiType":"BigQueryServer"}}}}]}
                """);
        JsonObject response = handler.execute(call);
        assertFalse(response.get("success").getAsBoolean());
        assertTrue(response.get("error").getAsString().contains("sourceResourceToProcess"));
    }

    private static ServiceCall trustedCall(String params) {
        ServiceCall call = new ServiceCall();
        call.setSource(ServiceCallSource.INTERNAL);
        call.putMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
        call.setParams(JsonParser.parseString(params).getAsJsonObject());
        return call;
    }
}
