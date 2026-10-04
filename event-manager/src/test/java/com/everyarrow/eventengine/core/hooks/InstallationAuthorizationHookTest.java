package com.everyarrow.eventengine.core.hooks;

import com.everyarrow.eventengine.core.services.runtime.*;
import com.everyarrow.eventengine.core.services.installation.InstallationAuthorizationHandler;
import com.everyarrow.eventengine.core.services.metadata.HealthCheckHandler;
import com.everyarrow.installation.*;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class InstallationAuthorizationHookTest {
    @TempDir Path root;
    @Test void missingAuthorizationDeniesBeforeBusinessHandler() {
        var hook = new InstallationAuthorizationHook(scope -> { throw new AuthorizationException("INSTALLATION_UNREGISTERED"); });
        var call = work();
        assertEquals("INSTALLATION_UNREGISTERED", assertThrows(SecurityAccessDeniedException.class, () -> hook.before(call)).getMessage());
    }
    @Test void forgedNamesAndParametersCannotGrantExemption() {
        var hook = new InstallationAuthorizationHook(scope -> { throw new AuthorizationException("INSTALLATION_UNREGISTERED"); });
        var call = work(); call.setType("event_manager.api.installation_status");
        call.getParams().addProperty("installation_id", "another-machine");
        call.getParams().addProperty(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
        assertThrows(SecurityAccessDeniedException.class, () -> hook.before(call));
    }
    @Test void realRecoveryAndHealthHandlersRemainAvailableWithoutEntitlement() {
        var hook = new InstallationAuthorizationHook(scope -> fail("Control calls must not require entitlement"));
        var call = work(); call.setHandler(new InstallationAuthorizationHandler(new InstallationAuthorization(root, null)));
        hook.before(call);
        call.setHandler(new HealthCheckHandler(null)); hook.before(call);
    }
    @Test void externalMetadataDoesNotExemptAProductCall() {
        var hook = new InstallationAuthorizationHook(scope -> { throw new AuthorizationException("INSTALLATION_UNREGISTERED"); });
        var call = work(); call.setSource(ServiceCallSource.REST);
        call.putMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA, true);
        SecurityContext context = new SecurityContext(); context.setSystemCall(true); call.setSecurityContext(context);
        assertThrows(SecurityAccessDeniedException.class, () -> hook.before(call));
    }
    @Test void authorizerReceivesExplicitEventManagerScope() {
        AtomicInteger calls = new AtomicInteger();
        var hook = new InstallationAuthorizationHook(scope -> { assertEquals("event_manager", scope); calls.incrementAndGet(); });
        hook.before(work()); assertEquals(1, calls.get());
    }
    private ServiceCall work() {
        ServiceCall call = new ServiceCall(); call.setType("customer.run");
        call.setHandler((params, type, source) -> new JsonObject()); return call;
    }
}
