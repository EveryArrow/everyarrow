package com.everyarrow.installation;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.*;
import java.util.*;

/** Public wire contract; signature verification proves possession, never customer approval. */
public record SignedInstallationRequest(String requestId, LifecycleAction action, String installationId,
        String machineKeySha256, long sequence, Instant requestedAt, String customerId,
        String approvalId, String digest) {
    public static SignedInstallationRequest verify(JsonObject envelope, LifecycleAction expected, Instant now) {
        try {
            String encoded = TokenJson.text(envelope, "proof");
            byte[] bytes = decode(encoded);
            JsonObject p = TokenJson.object(new String(bytes, StandardCharsets.UTF_8));
            if (TokenJson.number(p, "version") != 1 || !"installation_request".equals(TokenJson.text(p, "type")))
                throw new IllegalArgumentException();
            Set<String> fields = Set.of("version", "type", "requestId", "action", "installationId", "machineKeySha256",
                    "publicKey", "sequence", "requestedAt", "customerId", "approvalId");
            if (!fields.containsAll(p.keySet())) throw new IllegalArgumentException();
            byte[] keyBytes = Base64.getDecoder().decode(TokenJson.text(p, "publicKey"));
            PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(keyBytes));
            String fingerprint = hash(key.getEncoded());
            Signature verifier = Signature.getInstance("Ed25519"); verifier.initVerify(key); verifier.update(bytes);
            if (!verifier.verify(decode(TokenJson.text(envelope, "signature")))
                    || !fingerprint.equals(TokenJson.text(p, "machineKeySha256"))) throw new IllegalArgumentException();
            LifecycleAction action = LifecycleAction.valueOf(TokenJson.text(p, "action"));
            Instant at = TokenJson.instant(p, "requestedAt");
            long sequence = TokenJson.number(p, "sequence");
            if (action != expected || sequence < 0 || at.isAfter(now.plusSeconds(60))
                    || at.isBefore(now.minusSeconds(300))) throw new IllegalArgumentException();
            String requestId = uuid(TokenJson.text(p, "requestId"));
            String installation = TokenJson.text(p, "installationId");
            if (installation.length() > 200) throw new IllegalArgumentException();
            return new SignedInstallationRequest(requestId, action, installation, fingerprint, sequence, at,
                    p.has("customerId") ? TokenJson.text(p, "customerId") : null,
                    p.has("approvalId") ? uuid(TokenJson.text(p, "approvalId")) : null, hash(bytes));
        } catch (Exception ex) { throw new AuthorizationException("INVALID_MACHINE_PROOF"); }
    }
    private static String uuid(String value) {
        if (!UUID.fromString(value).toString().equals(value)) throw new IllegalArgumentException();
        return value;
    }
    private static byte[] decode(String value) {
        byte[] decoded = Base64.getUrlDecoder().decode(value);
        if (!Base64.getUrlEncoder().withoutPadding().encodeToString(decoded).equals(value)) throw new IllegalArgumentException();
        return decoded;
    }
    private static String hash(byte[] value) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value));
    }
}
