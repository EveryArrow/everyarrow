package com.everyarrow.eventengine.core.credits;

import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Verifies compact signed local execution-license tokens.
 */
public class ExecutionLicenseTokenVerifier {
    public static final String PUBLIC_KEY_CONFIG = "EA_EXECUTION_LICENSE_PUBLIC_KEY";
    public static final String KEY_ID_CONFIG = "EA_EXECUTION_LICENSE_KEY_ID";

    private static final Set<String> LOCAL_LICENSE_TYPES = Set.of("local_trial", "local_production");


    private final java.util.function.Function<String, java.security.PublicKey> keyResolver;

    public ExecutionLicenseTokenVerifier() {
        this(kid -> com.everyarrow.installation.AuthorityTrust.bundled().key(kid, Instant.now()));
    }

    ExecutionLicenseTokenVerifier(java.util.function.Function<String, java.security.PublicKey> keyResolver) {
        this.keyResolver = java.util.Objects.requireNonNull(keyResolver);
    }

    public VerifiedExecutionLicense verify(String token) {
        String trimmedToken = trimToNull(token);
        if (trimmedToken == null) {
            throw failure(ExecutionLicenseImportFailureReason.TOKEN_REQUIRED, "License token is required");
        }

        try {
            var verified = com.everyarrow.installation.SignedTokenVerifier.verify(trimmedToken, keyResolver);
            return verifiedPayload(verified.payload(), verified.keyId());
        } catch (com.everyarrow.installation.AuthorizationException ex) {
            ExecutionLicenseImportFailureReason reason = switch (ex.reason()) {
                case "UNSUPPORTED_TOKEN_HEADER" -> ExecutionLicenseImportFailureReason.UNSUPPORTED_ALGORITHM;
                case "VERIFIER_UNAVAILABLE" -> ExecutionLicenseImportFailureReason.VERIFIER_UNAVAILABLE;
                case "KEY_ID_MISMATCH" -> ExecutionLicenseImportFailureReason.KEY_ID_MISMATCH;
                default -> ExecutionLicenseImportFailureReason.INVALID_TOKEN;
            };
            throw failure(reason, ex.reason());
        }
    }

    private VerifiedExecutionLicense verifiedPayload(JsonObject payload, String keyId) {
        String licenseId = requiredString(payload, "licenseId");
        requireUuid(licenseId, "licenseId");
        String licenseType = requiredString(payload, "licenseType");
        if (!LOCAL_LICENSE_TYPES.contains(licenseType)) {
            throw failure(ExecutionLicenseImportFailureReason.INVALID_TOKEN,
                    "License token is not a local execution license");
        }

        String customerId = requiredString(payload, "customerId");
        String installationId = requiredString(payload, "installationId");
        long totalCredits = requiredNonNegativeLong(payload, "totalCredits");
        String validFrom = requiredInstant(payload, "validFrom");
        String validUntil = optionalInstant(payload, "validUntil");
        String issuedAt = requiredInstant(payload, "issuedAt");

        JsonObject metadata = new JsonObject();
        if (payload.has("metadata") && payload.get("metadata").isJsonObject()) {
            metadata = payload.getAsJsonObject("metadata").deepCopy().getAsJsonObject();
        }

        return new VerifiedExecutionLicense(
                licenseId,
                licenseType,
                customerId,
                installationId,
                totalCredits,
                validFrom,
                validUntil,
                issuedAt,
                keyId,
                metadata);
    }

    private String requiredString(JsonObject object, String key) {
        String value = stringValue(object, key);
        if (value == null) {
            throw failure(ExecutionLicenseImportFailureReason.INVALID_TOKEN,
                    "License token payload is missing " + key);
        }
        return value;
    }

    private long requiredNonNegativeLong(JsonObject object, String key) {
        try {
            if (object == null || !object.has(key) || object.get(key).isJsonNull()) {
                throw new IllegalArgumentException(key + " is missing");
            }
            long value = object.get(key).getAsLong();
            if (value < 0) {
                throw new IllegalArgumentException(key + " is negative");
            }
            return value;
        } catch (Exception ex) {
            throw failure(ExecutionLicenseImportFailureReason.INVALID_TOKEN,
                    "License token payload has invalid " + key);
        }
    }

    private String requiredInstant(JsonObject object, String key) {
        String value = requiredString(object, key);
        parseInstant(value, key);
        return value;
    }

    private String optionalInstant(JsonObject object, String key) {
        String value = stringValue(object, key);
        if (value == null) {
            return null;
        }
        parseInstant(value, key);
        return value;
    }

    private void parseInstant(String value, String key) {
        try {
            Instant.parse(value);
        } catch (Exception ex) {
            throw failure(ExecutionLicenseImportFailureReason.INVALID_TOKEN,
                    "License token payload has invalid " + key);
        }
    }

    private void requireUuid(String value, String key) {
        try {
            UUID.fromString(value);
        } catch (Exception ex) {
            throw failure(ExecutionLicenseImportFailureReason.INVALID_TOKEN,
                    "License token payload has invalid " + key);
        }
    }

    private String stringValue(JsonObject object, String key) {
        if (object == null || key == null || !object.has(key) || object.get(key).isJsonNull()) {
            return null;
        }
        try {
            return trimToNull(object.get(key).getAsString());
        } catch (Exception ex) {
            return null;
        }
    }

    private ExecutionLicenseImportException failure(ExecutionLicenseImportFailureReason reason, String message) {
        return new ExecutionLicenseImportException(reason, message);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }
}
