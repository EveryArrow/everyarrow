package com.everyarrow.installation;

import com.google.gson.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class InstallationAuthorizationTest {
    @TempDir Path root;
    final Instant initial = Instant.parse("2026-10-02T12:00:00Z");
    MutableClock clock;
    KeyPair first, next;
    AuthorityTrust trust;
    InstallationAuthorization installation;
    @BeforeEach void setup() throws Exception {
        clock = new MutableClock(initial);
        first = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        next = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        trust = trust(Map.of("first", first, "next", next));
        installation = client(root.resolve("machine"), trust);
    }
    @Test void startsUnregisteredWithStablePrivateIdentityAcrossRestarts() throws Exception {
        JsonObject before = installation.status();
        assertEquals("unregistered", before.get("state").getAsString());
        assertFalse(before.get("authorized").getAsBoolean());
        assertEquals(before, client(root.resolve("machine"), trust).status());
        assertFalse(before.has("privateKey")); assertFalse(before.has("token"));
        assertThrows(AuthorizationException.class, () -> installation.require("dittoe"));
        var statePath = root.resolve("machine/installation-state.json");
        if (Files.getFileAttributeView(statePath, java.nio.file.attribute.PosixFileAttributeView.class) != null)
            assertEquals("rw-------", java.nio.file.attribute.PosixFilePermissions.toString(Files.getPosixFilePermissions(statePath)));
    }
    @Test void activationAndRestartDoNotRequireOrMintCredits() throws Exception {
        activate(installation, 1);
        installation.require("event_manager"); installation.require("dittoe");
        client(root.resolve("machine"), trust).require("dittoe");
        assertFalse(installation.status().has("credits"));
    }
    @Test void wrongSignatureAndArbitraryAuthorityCannotActivate() throws Exception {
        JsonObject claims = claims(installation, LifecycleAction.ACTIVATE, 1);
        KeyPair attacker = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
        denied("INVALID_SIGNATURE", () -> installation.importToken(sign(claims, attacker, "first")));
        denied("UNTRUSTED_KEY", () -> installation.importToken(sign(claims, attacker, "customer-configured")));
    }
    @Test void installationIdAndMachineKeyAreBothBound() throws Exception {
        JsonObject claims = claims(installation, LifecycleAction.ACTIVATE, 1);
        JsonObject wrongId = claims.deepCopy(); wrongId.addProperty("installationId", "other-installation");
        denied("INSTALLATION_MISMATCH", () -> installation.importToken(sign(wrongId, first, "first")));
        claims.addProperty("machineKeySha256", "00".repeat(32));
        denied("MACHINE_KEY_MISMATCH", () -> installation.importToken(sign(claims, first, "first")));
    }
    @Test void anotherWorkerNeedsItsOwnEnrollment() throws Exception {
        String token = activate(installation, 1);
        var worker = client(root.resolve("worker"), trust);
        worker.prepare(LifecycleAction.ACTIVATE);
        assertThrows(AuthorizationException.class, () -> worker.importToken(token));
        activate(worker, 1); worker.require("dittoe");
        assertNotEquals(installation.installationId(), worker.installationId());
    }
    @Test void copiedWholeStateHasBoundedOfflineCloneLimitation() throws Exception {
        activate(installation, 1);
        Path clonePath = root.resolve("clone"); Files.createDirectories(clonePath);
        Files.copy(root.resolve("machine/installation-state.json"), clonePath.resolve("installation-state.json"));
        var clone = client(clonePath, trust);
        // A complete customer-controlled copy cannot be locally distinguished. Never claim otherwise.
        clone.require("dittoe");
        clock.now = initial.plusSeconds(301);
        assertThrows(AuthorizationException.class, () -> clone.require("dittoe"));
    }
    @Test void signedDeadlinesProduceAllTimeStatesAndCannotExtendGrace() throws Exception {
        activate(installation, 1); assertState("active");
        clock.now = initial.plusSeconds(100); assertState("renewal_pending"); installation.require("dittoe");
        clock.now = initial.plusSeconds(200); assertState("grace"); installation.require("dittoe");
        clock.now = initial.plusSeconds(300); assertState("expired");
        assertThrows(AuthorizationException.class, () -> installation.require("dittoe"));
        assertNotNull(installation.prepare(LifecycleAction.RECOVER));
    }
    @Test void scopeDoesNotFollowControllerAuthorization() throws Exception {
        JsonObject c = claims(installation, LifecycleAction.ACTIVATE, 1);
        c.add("scopes", JsonParser.parseString("[\"event_manager\"]"));
        installation.importToken(sign(c, first, "first")); installation.require("event_manager");
        denied("SCOPE_NOT_AUTHORIZED", () -> installation.require("dittoe"));
    }
    @Test void replayAndConflictingEqualSequenceDoNotOverwriteRenewal() throws Exception {
        String old = activate(installation, 1);
        JsonObject renewal = claims(installation, LifecycleAction.RENEW, 2);
        String current = sign(renewal, first, "first"); installation.importToken(current);
        denied("AUTHORIZATION_REPLAY", () -> installation.importToken(old));
        renewal.addProperty("entitlementId", "conflicting");
        denied("AUTHORIZATION_REPLAY", () -> installation.importToken(sign(renewal, first, "first")));
        assertEquals("active", installation.importToken(current).get("state").getAsString());
    }
    @Test void revocationPersistsAndOrdinaryRenewalCannotUndoIt() throws Exception {
        String old = activate(installation, 1);
        JsonObject revoke = claims(installation, LifecycleAction.DEACTIVATE, 2); revoke.addProperty("status", "revoked");
        installation.importToken(sign(revoke, first, "first")); assertState("revoked");
        denied("AUTHORIZATION_REPLAY", () -> installation.importToken(old));
        JsonObject renewal = claims(installation, LifecycleAction.RENEW, 3);
        denied("RECOVERY_REQUIRED", () -> installation.importToken(sign(renewal, first, "first")));
        assertEquals("revoked", client(root.resolve("machine"), trust).status().get("state").getAsString());
    }
    @Test void recoveryNeedsNewMatchingRequestAndRevokedPredecessorSequence() throws Exception {
        activate(installation, 1); installation.deactivate(); assertState("revoked");
        JsonObject recovery = claims(installation, LifecycleAction.RECOVER, 2);
        denied("RECOVERY_REQUIRED", () -> installation.importToken(sign(recovery, first, "first")));
        recovery.addProperty("replacesSequence", 1);
        installation.importToken(sign(recovery, first, "first")); assertState("active");
    }
    @Test void lostIdentityCanExportRecoveryRequestWithoutOldKeyOrEntitlement() {
        var replacement = client(root.resolve("replacement"), trust);
        JsonObject request = replacement.prepare(LifecycleAction.RECOVER);
        JsonObject proof = decodeProof(request);
        assertEquals("RECOVER", proof.get("action").getAsString());
        assertEquals(0, proof.get("sequence").getAsLong());
        assertFalse(request.toString().contains("privateKey"));
        assertEquals("unregistered", replacement.status().get("state").getAsString());
    }
    @Test void keyRotationAcceptsOverlapAndRejectsWithdrawnKey() throws Exception {
        activate(installation, 1);
        assertFalse(client(root.resolve("machine"), trust(Map.of("next", next))).status().get("authorized").getAsBoolean());
        JsonObject renewal = claims(installation, LifecycleAction.RENEW, 2);
        installation.importToken(sign(renewal, next, "next"));
        client(root.resolve("machine"), trust(Map.of("next", next))).require("dittoe");
    }
    @Test void withdrawalWindowAndNotYetValidTokenFailClosed() throws Exception {
        JsonObject claims = claims(installation, LifecycleAction.ACTIVATE, 1);
        claims.addProperty("validFrom", initial.plusSeconds(50).toString());
        denied("AUTHORIZATION_NOT_CURRENT", () -> installation.importToken(sign(claims, first, "first")));
        var retired = new AuthorityTrust("EveryArrow", null, Map.of("first", new AuthorityTrust.Key(first.getPublic(), initial.minusSeconds(100), initial)));
        assertThrows(AuthorizationException.class, () -> SignedTokenVerifier.verify(sign(claims, first, "first"), kid -> retired.key(kid, initial)));
    }
    @Test void clockRollbackCannotRestoreAnExpiredLease() throws Exception {
        activate(installation, 1); clock.now = initial.plusSeconds(300); assertState("expired");
        clock.now = initial; assertEquals("CLOCK_ROLLBACK", installation.status().get("reason").getAsString());
        assertThrows(AuthorizationException.class, () -> installation.require("dittoe"));
    }
    @Test void malformedIdentityIsNotSilentlyReplaced() throws Exception {
        installation.status(); Path file = root.resolve("machine/installation-state.json"); Files.writeString(file, "{}");
        assertFalse(installation.status().get("authorized").getAsBoolean());
        assertEquals("{}", Files.readString(file));
    }
    @Test void duplicateJsonFieldsAndUnsupportedVersionFailBeforeImport() throws Exception {
        JsonObject claims = claims(installation, LifecycleAction.ACTIVATE, 1);
        claims.addProperty("version", 2);
        denied("INVALID_AUTHORIZATION_TYPE", () -> installation.importToken(sign(claims, first, "first")));
        String duplicate = claims.toString().replaceFirst("\\{", "{\"version\":1,");
        denied("INVALID_JSON", () -> installation.importToken(signText(duplicate, first, "first")));
    }
    @Test void aDifferentCustomerCannotReplaceCurrentAuthorization() throws Exception {
        activate(installation, 1); JsonObject renewal = claims(installation, LifecycleAction.RENEW, 2);
        renewal.addProperty("customerId", "someone-else");
        denied("CUSTOMER_MISMATCH", () -> installation.importToken(sign(renewal, first, "first")));
    }
    @Test void concurrentDuplicateImportsAreIdempotent() throws Exception {
        String token = sign(claims(installation, LifecycleAction.ACTIVATE, 1), first, "first");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> installation.importToken(token));
            var b = executor.submit(() -> client(root.resolve("machine"), trust).importToken(token));
            assertTrue(a.get().get("authorized").getAsBoolean()); assertTrue(b.get().get("authorized").getAsBoolean());
        }
        assertEquals(1, installation.status().get("sequence").getAsLong());
    }
    @Test void trustAndStateCannotBeBootstrappedFromCustomerSigningConfiguration() {
        denied("UNTRUSTED_KEY", () -> AuthorityTrust.bundled().key("customer-key", initial));
        assertEquals("INSTALLATION_STORAGE_NOT_CONFIGURED", new InstallationAuthorization(null, null, trust, clock).status().get("reason").getAsString());
        assertThrows(AuthorizationException.class, () -> new AuthorityTrust("EveryArrow", java.net.URI.create("http://attacker.invalid"), Map.of()));
    }
    @Test void aSupersededRequestCannotImportAnOtherwiseValidResponse() throws Exception {
        JsonObject previous = claims(installation, LifecycleAction.ACTIVATE, 1);
        installation.prepare(LifecycleAction.ACTIVATE, UUID.randomUUID().toString());
        denied("AUTHORIZATION_REQUEST_MISMATCH", () -> installation.importToken(sign(previous, first, "first")));
    }
    @Test void replacementMachineCanRecoverWithoutImportingTheLostMachineKey() throws Exception {
        activate(installation, 1);
        var replacement = client(root.resolve("replacement"), trust);
        JsonObject response = claims(replacement, LifecycleAction.RECOVER, 1);
        // The private service must verify the customer and revoke the predecessor before issuing this response.
        replacement.importToken(sign(response, first, "first"));
        replacement.require("dittoe");
        assertNotEquals(installation.installationId(), replacement.installationId());
    }
    @Test void transferCanReplaceLocalDeactivationOnlyWithMatchingSequence() throws Exception {
        activate(installation, 1); installation.deactivate();
        JsonObject transfer = claims(installation, LifecycleAction.TRANSFER, 2);
        transfer.addProperty("replacesSequence", 1);
        installation.importToken(sign(transfer, next, "next"));
        installation.require("event_manager");
    }
    @Test void hostEnvironmentPreservesLegacyIdWithoutExposingAuthorityConfiguration() {
        var client = InstallationAuthorization.fromEnvironment(key -> switch (key) {
            case "EA_INSTALLATION_STATE_DIRECTORY" -> root.resolve("legacy").toString();
            case "EA_EXECUTION_INSTALLATION_ID" -> "legacy-installation";
            default -> throw new AssertionError("Unexpected configuration key: " + key);
        });
        assertEquals("legacy-installation", client.installationId());
        assertEquals("unregistered", client.status().get("state").getAsString());
    }
    private InstallationAuthorization client(Path p, AuthorityTrust t) { return new InstallationAuthorization(p, null, t, clock); }
    private AuthorityTrust trust(Map<String, KeyPair> pairs) {
        Map<String, AuthorityTrust.Key> keys = new HashMap<>();
        pairs.forEach((id, pair) -> keys.put(id, new AuthorityTrust.Key(pair.getPublic(), initial.minusSeconds(60), initial.plusSeconds(10000))));
        return new AuthorityTrust("EveryArrow", null, keys);
    }
    private String activate(InstallationAuthorization target, long sequence) throws Exception {
        String token = sign(claims(target, LifecycleAction.ACTIVATE, sequence), first, "first"); target.importToken(token); return token;
    }
    private JsonObject claims(InstallationAuthorization target, LifecycleAction action, long sequence) {
        JsonObject proof = decodeProof(target.prepare(action)), c = new JsonObject();
        c.addProperty("version", 1); c.addProperty("type", "installation_authorization"); c.addProperty("issuer", "EveryArrow");
        c.addProperty("customerId", "customer-1"); c.addProperty("entitlementId", "entitlement-1");
        c.add("installationId", proof.get("installationId")); c.add("machineKeySha256", proof.get("machineKeySha256"));
        c.add("requestId", proof.get("requestId")); c.addProperty("action", action.name()); c.addProperty("sequence", sequence); c.addProperty("replacesSequence", 0);
        c.addProperty("status", "active"); c.add("scopes", JsonParser.parseString("[\"event_manager\",\"dittoe\"]"));
        c.addProperty("issuedAt", clock.now.toString()); c.addProperty("validFrom", initial.toString());
        c.addProperty("renewAfter", initial.plusSeconds(100).toString()); c.addProperty("expiresAt", initial.plusSeconds(200).toString()); c.addProperty("graceUntil", initial.plusSeconds(300).toString()); return c;
    }
    private JsonObject decodeProof(JsonObject request) { return JsonParser.parseString(new String(Base64.getUrlDecoder().decode(request.get("proof").getAsString()), StandardCharsets.UTF_8)).getAsJsonObject(); }
    private String sign(JsonObject claims, KeyPair pair, String kid) throws Exception { return signText(claims.toString(), pair, kid); }
    private String signText(String text, KeyPair pair, String kid) throws Exception {
        JsonObject h = new JsonObject(); h.addProperty("alg", "Ed25519"); h.addProperty("kid", kid);
        var encoder = Base64.getUrlEncoder().withoutPadding();
        String input = encoder.encodeToString(h.toString().getBytes(StandardCharsets.UTF_8)) + "." + encoder.encodeToString(text.getBytes(StandardCharsets.UTF_8));
        Signature signer = Signature.getInstance("Ed25519"); signer.initSign(pair.getPrivate()); signer.update(input.getBytes(StandardCharsets.US_ASCII));
        return input + "." + encoder.encodeToString(signer.sign());
    }
    private void assertState(String expected) { assertEquals(expected, installation.status().get("state").getAsString()); }
    private void denied(String reason, org.junit.jupiter.api.function.Executable action) { assertEquals(reason, assertThrows(AuthorizationException.class, action).reason()); }
    static final class MutableClock extends Clock {
        Instant now; MutableClock(Instant now) { this.now = now; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
