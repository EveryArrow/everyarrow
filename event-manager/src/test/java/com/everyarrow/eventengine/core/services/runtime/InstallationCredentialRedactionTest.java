package com.everyarrow.eventengine.core.services.runtime;
import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class InstallationCredentialRedactionTest {
    @Test void activationRecoveryAndAuthorizationMaterialNeverAppearsInDiagnosticJson() {
        JsonObject input = new JsonObject();
        for (String key : new String[]{"authorizationToken", "activationKey", "accountProof", "accessToken", "verificationCode", "recoveryCode", "signature", "proof"}) input.addProperty(key, "sensitive-value");
        String redacted = SensitiveJsonRedactor.redact(input).toString();
        assertFalse(redacted.contains("sensitive-value")); assertTrue(redacted.contains("[REDACTED]"));
    }
}
