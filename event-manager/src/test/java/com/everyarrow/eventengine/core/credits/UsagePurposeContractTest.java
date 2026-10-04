package com.everyarrow.eventengine.core.credits;

import com.everyarrow.eventengine.core.adapters.AnnotationDefinitionBuilder;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.eventengine.spi.annotations.ServiceCallName;
import com.everyarrow.eventengine.spi.model.ServiceCallDefinition;
import com.everyarrow.eventengine.spi.model.UsagePurpose;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class UsagePurposeContractTest {
    @Test
    void authoringPurposeSurvivesTheCanonicalRegistryRoundTrip() {
        var annotated = AnnotationDefinitionBuilder.buildDefinition(Authoring.class);
        var loaded = ServiceCallDefinition.fromJson(ServiceCallDefinition.toJson(annotated));
        var discovered = ServiceCallDefinition.fromDb("configuration.save", "product", "configuration",
                "save", "POST", "/configuration", "Save configuration", "jsonb", loaded.getAnnotations());
        assertEquals(UsagePurpose.AUTHORING, discovered.getAnnotations().call.usagePurpose);
    }

    @Test
    void boundPurposeCannotBeChangedMidExecution() {
        var parent = new ServiceCall();
        parent.getExecutionContext().bindUsagePurpose(UsagePurpose.AUTHORING);
        assertThrows(IllegalStateException.class,
                () -> parent.getExecutionContext().bindUsagePurpose(UsagePurpose.OPERATION));
    }

    @ServiceCallName(value = "configuration.save", usagePurpose = UsagePurpose.AUTHORING)
    static class Authoring { }
}
