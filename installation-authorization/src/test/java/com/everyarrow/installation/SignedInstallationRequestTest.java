package com.everyarrow.installation;

import com.google.gson.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.time.Instant;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class SignedInstallationRequestTest {
    @TempDir Path root;
    @Test void proofBindsApprovalAndSurvivesRestartForRetry() {
        var installation = new InstallationAuthorization(root.resolve("identity"), null);
        String approval = UUID.randomUUID().toString();
        JsonObject first = installation.prepare(LifecycleAction.ACTIVATE, approval);
        var verified = SignedInstallationRequest.verify(first, LifecycleAction.ACTIVATE, Instant.now());
        assertEquals(approval, verified.approvalId());
        assertEquals(installation.installationId(), verified.installationId());
        assertEquals(first, new InstallationAuthorization(root.resolve("identity"), null).prepare(LifecycleAction.ACTIVATE, approval));
        assertNotEquals(first, installation.prepare(LifecycleAction.ACTIVATE, UUID.randomUUID().toString()));
    }
    @Test void changedProofWrongActionBadSignatureAndExpiredRequestFail() {
        JsonObject request = new InstallationAuthorization(root.resolve("identity"), null).prepare(LifecycleAction.ACTIVATE);
        assertThrows(AuthorizationException.class, () -> SignedInstallationRequest.verify(request, LifecycleAction.RENEW, Instant.now()));
        assertThrows(AuthorizationException.class, () -> SignedInstallationRequest.verify(request, LifecycleAction.ACTIVATE, Instant.now().plusSeconds(301)));
        JsonObject changed = request.deepCopy(); changed.addProperty("proof", request.get("proof").getAsString() + "=");
        assertThrows(AuthorizationException.class, () -> SignedInstallationRequest.verify(changed, LifecycleAction.ACTIVATE, Instant.now()));
        request.addProperty("signature", "AAAA");
        assertThrows(AuthorizationException.class, () -> SignedInstallationRequest.verify(request, LifecycleAction.ACTIVATE, Instant.now()));
    }
}
