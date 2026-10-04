package com.everyarrow.installation;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.*;

/** Signature possession proof. The private authority must also check customer and registered machine. */
public record SignedMachineRequest(String requestId, String purpose, String customerId,
        String installationId, String machineKeySha256, long sequence, JsonObject data) {
    public SignedMachineRequest { data = data.deepCopy(); }
    @Override public JsonObject data() { return data.deepCopy(); }

    public static SignedMachineRequest verify(JsonObject envelope, String expectedPurpose, Instant now) {
        try {
            if (envelope == null || envelope.toString().length() > 32768
                    || !envelope.keySet().equals(Set.of("proof", "signature"))) throw new IllegalArgumentException();
            byte[] bytes = Base64.getUrlDecoder().decode(TokenJson.text(envelope, "proof"));
            if (bytes.length > 24576) throw new IllegalArgumentException();
            JsonObject proof = TokenJson.object(new String(bytes, StandardCharsets.UTF_8));
            if (!proof.keySet().equals(Set.of("version", "type", "purpose", "requestId", "customerId",
                    "installationId", "sequence", "publicKey", "machineKeySha256", "requestedAt", "data"))
                    || TokenJson.number(proof, "version") != 1
                    || !"machine_request".equals(TokenJson.text(proof, "type"))
                    || !expectedPurpose.equals(TokenJson.text(proof, "purpose"))) throw new IllegalArgumentException();
            PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(
                    Base64.getDecoder().decode(TokenJson.text(proof, "publicKey"))));
            String fingerprint = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(key.getEncoded()));
            Signature verifier = Signature.getInstance("Ed25519"); verifier.initVerify(key); verifier.update(bytes);
            if (!verifier.verify(Base64.getUrlDecoder().decode(TokenJson.text(envelope, "signature")))
                    || !fingerprint.equals(TokenJson.text(proof, "machineKeySha256"))) throw new IllegalArgumentException();
            Instant at = TokenJson.instant(proof, "requestedAt");
            if (at.isAfter(now.plusSeconds(60)) || at.isBefore(now.minusSeconds(300))) throw new IllegalArgumentException();
            String id = TokenJson.text(proof, "requestId");
            if (!UUID.fromString(id).toString().equals(id) || TokenJson.number(proof, "sequence") < 1)
                throw new IllegalArgumentException();
            String customer = TokenJson.text(proof, "customerId"), installation = TokenJson.text(proof, "installationId");
            if (customer.length() > 200 || installation.length() > 200 || !proof.get("data").isJsonObject())
                throw new IllegalArgumentException();
            return new SignedMachineRequest(id, expectedPurpose, customer, installation, fingerprint,
                    TokenJson.number(proof, "sequence"), proof.getAsJsonObject("data"));
        } catch (Exception ex) { throw new AuthorizationException("INVALID_MACHINE_PROOF"); }
    }
}
