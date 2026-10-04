package com.everyarrow.dittoe.swarm.runner.instrumentation;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InstrumentationDomainNamesTest {
    @Test
    void dittoeRunnerUsesCanonicalPerchFilterValues() {
        JsonObject params = new JsonObject();

        Instrumentation.addPerchDomainNames(params);

        assertEquals("DITTOE", params.get("application_name").getAsString());
        assertEquals("EveryArrow", params.get("system_name").getAsString());
    }
}
