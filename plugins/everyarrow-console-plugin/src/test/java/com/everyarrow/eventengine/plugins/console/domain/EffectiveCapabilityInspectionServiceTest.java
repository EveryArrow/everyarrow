package com.everyarrow.eventengine.plugins.console.domain;

import com.everyarrow.eventengine.core.hooks.SecurityAccessDeniedException;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EffectiveCapabilityInspectionServiceTest {
    @Test void missingAuthenticationCannotInspectAnotherPrincipal() {
        JsonObject input = new JsonObject(); input.addProperty("principal_id", "00000000-0000-4000-8000-000000000001");
        assertThrows(SecurityAccessDeniedException.class, () -> new EffectiveCapabilityInspectionService().list(null,input));
        SecurityContext actor = new SecurityContext(); actor.setPrincipalId("00000000-0000-4000-8000-000000000002");
        assertThrows(SecurityAccessDeniedException.class, () -> new EffectiveCapabilityInspectionService().list(actor,input));
    }
}
