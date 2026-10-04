package com.everyarrow.installation;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.*;
import java.util.*;

/** Customer-side machine authorization, deliberately independent of any credit ledger. */
public final class InstallationAuthorization {
    public static final String STATE_DIRECTORY = "EA_INSTALLATION_STATE_DIRECTORY";
    private final InstallationStore store;
    private final AuthorityTrust trust;
    private final Clock clock;
    public InstallationAuthorization(Path directory, String existingInstallationId) {
        this(directory, existingInstallationId, AuthorityTrust.bundled(), Clock.systemUTC());
    }
    InstallationAuthorization(Path directory, String existingId, AuthorityTrust trust, Clock clock) {
        this.store = new InstallationStore(directory, existingId); this.trust = Objects.requireNonNull(trust); this.clock = Objects.requireNonNull(clock);
    }
    public static InstallationAuthorization fromEnvironment() {
        return fromEnvironment(System::getenv);
    }
    /** Consume the host's existing environment resolver for storage and legacy ID only, never trust. */
    public static InstallationAuthorization fromEnvironment(java.util.function.Function<String, String> environment) {
        String path = environment.apply(STATE_DIRECTORY);
        return new InstallationAuthorization(path == null || path.isBlank() ? null : Path.of(path),
                environment.apply("EA_EXECUTION_INSTALLATION_ID"));
    }
    AuthorityTrust trust() { return trust; }
    public JsonObject status() {
        try { return store.update(this::status); }
        catch (AuthorizationException ex) { return denied(InstallationState.UNREGISTERED, ex.reason()); }
    }
    public void require(String scope) {
        JsonObject status = store.update(state -> {
            JsonObject result = status(state);
            if (result.get("authorized").getAsBoolean()) {
                SignedAuthorization token = verify(state);
                if (!token.scopes().contains(scope)) return denied(InstallationState.EXPIRED, "SCOPE_NOT_AUTHORIZED");
            }
            return result;
        });
        if (!status.get("authorized").getAsBoolean()) throw new AuthorizationException(TokenJson.text(status, "reason"));
    }
    /** Signed proof is safe to send to EA. The installation private key never leaves the store. */
    public JsonObject prepare(LifecycleAction action) {
        return prepare(action, null);
    }
    public JsonObject prepare(LifecycleAction action, String approvalId) {
        return store.update(state -> {
            if (action == LifecycleAction.DEACTIVATE) state.addProperty("deactivated", true);
            if (state.has("pendingEnvelope")) {
                try {
                    var pending = SignedInstallationRequest.verify(state.getAsJsonObject("pendingEnvelope"), action, clock.instant());
                    if (Objects.equals(approvalId, pending.approvalId())) return state.getAsJsonObject("pendingEnvelope").deepCopy();
                } catch (AuthorizationException ignored) { /* Expired or different action: a new explicit request. */ }
            }
            String requestId = UUID.randomUUID().toString();
            state.addProperty("pendingRequestId", requestId); state.addProperty("pendingAction", action.name());
            JsonObject proof = new JsonObject(); proof.addProperty("version", 1); proof.addProperty("type", "installation_request");
            proof.addProperty("requestId", requestId); proof.addProperty("action", action.name());
            proof.addProperty("installationId", TokenJson.text(state, "installationId"));
            proof.addProperty("machineKeySha256", InstallationStore.fingerprint(state));
            proof.addProperty("publicKey", TokenJson.text(state, "publicKey"));
            proof.addProperty("sequence", TokenJson.number(state, "sequence"));
            proof.addProperty("requestedAt", clock.instant().toString());
            if (approvalId != null) proof.addProperty("approvalId", approvalId);
            if (state.has("customerId")) proof.add("customerId", state.get("customerId"));
            byte[] bytes = proof.toString().getBytes(StandardCharsets.UTF_8);
            JsonObject request = new JsonObject();
            request.addProperty("proof", Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
            request.addProperty("signature", Base64.getUrlEncoder().withoutPadding().encodeToString(InstallationStore.sign(state, bytes)));
            state.add("pendingEnvelope", request.deepCopy());
            return request;
        });
    }
    public JsonObject importToken(String token) {
        return store.update(state -> {
            Instant now = clock.instant(); SignedAuthorization incoming = SignedAuthorization.verify(token, trust, now);
            requireIdentity(state, incoming);
            long previous = TokenJson.number(state, "sequence");
            if (incoming.sequence() == previous && state.has("token") && token.equals(TokenJson.text(state, "token"))) return status(state);
            if (incoming.sequence() <= previous) throw new AuthorizationException("AUTHORIZATION_REPLAY");
            if (!incoming.revoked()) {
                if (!incoming.requestId().equals(optional(state, "pendingRequestId")) || !incoming.action().name().equals(optional(state, "pendingAction")))
                    throw new AuthorizationException("AUTHORIZATION_REQUEST_MISMATCH");
                if (incoming.action() == LifecycleAction.DEACTIVATE) throw new AuthorizationException("INVALID_DEACTIVATION_RESPONSE");
                boolean wasRevoked = state.get("deactivated").getAsBoolean() || (state.has("revoked") && state.get("revoked").getAsBoolean());
                if (wasRevoked && (!incoming.action().replacesAuthorization() || incoming.replacesSequence() != previous))
                    throw new AuthorizationException("RECOVERY_REQUIRED");
                if (!incoming.state(now).permitsWork()) throw new AuthorizationException("AUTHORIZATION_NOT_CURRENT");
            }
            if (state.has("customerId") && !incoming.customerId().equals(TokenJson.text(state, "customerId"))) throw new AuthorizationException("CUSTOMER_MISMATCH");
            state.addProperty("customerId", incoming.customerId()); state.addProperty("sequence", incoming.sequence());
            state.addProperty("token", token); state.addProperty("revoked", incoming.revoked());
            if (!incoming.revoked() && incoming.action().replacesAuthorization()) state.addProperty("deactivated", false);
            state.remove("pendingRequestId"); state.remove("pendingAction");
            state.remove("pendingEnvelope");
            return status(state);
        });
    }
    public JsonObject deactivate() { prepare(LifecycleAction.DEACTIVATE); return status(); }
    public String installationId() { return store.update(state -> TokenJson.text(state, "installationId")); }

    /** Sign a bounded request for a demonstrated authority consumer; never expose the machine key. */
    public JsonObject signMachineRequest(String purpose, String requestId, JsonObject data) {
        if (purpose == null || !purpose.matches("[a-z][a-z0-9_.]{1,100}") || data == null
                || data.toString().length() > 16384 || !UUID.fromString(requestId).toString().equals(requestId))
            throw new AuthorizationException("INVALID_MACHINE_REQUEST");
        return store.update(state -> {
            SignedAuthorization token = verify(state);
            if (!status(state).get("authorized").getAsBoolean()) throw new AuthorizationException("INSTALLATION_NOT_AUTHORIZED");
            JsonObject proof = new JsonObject();
            proof.addProperty("version", 1); proof.addProperty("type", "machine_request");
            proof.addProperty("purpose", purpose); proof.addProperty("requestId", requestId);
            proof.addProperty("customerId", token.customerId());
            proof.addProperty("installationId", token.installationId());
            proof.addProperty("sequence", token.sequence());
            proof.addProperty("publicKey", TokenJson.text(state, "publicKey"));
            proof.addProperty("machineKeySha256", InstallationStore.fingerprint(state));
            proof.addProperty("requestedAt", clock.instant().toString()); proof.add("data", data.deepCopy());
            byte[] bytes = proof.toString().getBytes(StandardCharsets.UTF_8);
            JsonObject envelope = new JsonObject();
            envelope.addProperty("proof", Base64.getUrlEncoder().withoutPadding().encodeToString(bytes));
            envelope.addProperty("signature", Base64.getUrlEncoder().withoutPadding().encodeToString(InstallationStore.sign(state, bytes)));
            return envelope;
        });
    }

    private JsonObject status(JsonObject state) {
        Instant now = clock.instant();
        JsonObject result;
        if (state.has("lastObservedAt") && now.isBefore(TokenJson.instant(state, "lastObservedAt"))) {
            result = denied(InstallationState.EXPIRED, "CLOCK_ROLLBACK");
        } else {
            state.addProperty("lastObservedAt", now.toString());
            if (state.get("deactivated").getAsBoolean() || (state.has("revoked") && state.get("revoked").getAsBoolean())) result = denied(InstallationState.REVOKED, "INSTALLATION_REVOKED");
            else if (!state.has("token")) result = denied(InstallationState.UNREGISTERED, "INSTALLATION_UNREGISTERED");
            else {
                try {
                    SignedAuthorization token = verify(state);
                    InstallationState phase = token.state(now);
                    result = denied(phase, phase.permitsWork() ? "AUTHORIZED" : "ENTITLEMENT_EXPIRED");
                    result.addProperty("customerId", token.customerId()); result.addProperty("entitlementId", token.entitlementId());
                    result.addProperty("renewAfter", token.renewAfter().toString()); result.addProperty("expiresAt", token.expiresAt().toString()); result.addProperty("graceUntil", token.graceUntil().toString());
                } catch (AuthorizationException ex) { result = denied(InstallationState.EXPIRED, ex.reason()); }
            }
        }
        result.addProperty("installationId", TokenJson.text(state, "installationId"));
        result.addProperty("machineKeySha256", InstallationStore.fingerprint(state)); result.addProperty("sequence", TokenJson.number(state, "sequence"));
        return result;
    }
    private SignedAuthorization verify(JsonObject state) {
        SignedAuthorization token = SignedAuthorization.verify(TokenJson.text(state, "token"), trust, clock.instant());
        requireIdentity(state, token);
        if (token.sequence() != TokenJson.number(state, "sequence")) throw new AuthorizationException("INSTALLATION_STATE_CORRUPT");
        return token;
    }
    private static void requireIdentity(JsonObject state, SignedAuthorization token) {
        if (!token.installationId().equals(TokenJson.text(state, "installationId"))) throw new AuthorizationException("INSTALLATION_MISMATCH");
        if (!token.machineKeySha256().equals(InstallationStore.fingerprint(state))) throw new AuthorizationException("MACHINE_KEY_MISMATCH");
    }
    private static String optional(JsonObject state, String key) { return state.has(key) ? TokenJson.text(state, key) : null; }
    private static JsonObject denied(InstallationState state, String reason) {
        JsonObject result = new JsonObject(); result.addProperty("state", state.name().toLowerCase(Locale.ROOT));
        result.addProperty("authorized", state.permitsWork()); result.addProperty("reason", reason); return result;
    }
}
