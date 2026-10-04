package com.everyarrow.installation;

import com.google.gson.*;
import java.time.Instant;
import java.util.*;

public record SignedAuthorization(String customerId, String installationId, String machineKeySha256,
        String entitlementId, long sequence, boolean revoked, Set<String> scopes, Instant issuedAt,
        Instant validFrom, Instant renewAfter, Instant expiresAt, Instant graceUntil,
        LifecycleAction action, String requestId, long replacesSequence) {
    static SignedAuthorization verify(String token, AuthorityTrust trust, Instant now) {
        var verified = SignedTokenVerifier.verify(token, kid -> trust.key(kid, now));
        JsonObject p = verified.payload();
        if (TokenJson.number(p, "version") != 1 || !"installation_authorization".equals(TokenJson.text(p, "type"))
                || !trust.issuer().equals(TokenJson.text(p, "issuer"))) throw new AuthorizationException("INVALID_AUTHORIZATION_TYPE");
        SignedAuthorization authorization = validateClaims(p, now);
        trust.validateIssuedAt(verified.keyId(), authorization.issuedAt());
        return authorization;
    }
    /** Shared validation used by the private operator issuer; it is not an issuance decision. */
    public static SignedAuthorization validateClaims(JsonObject p, Instant now) {
        if (TokenJson.number(p, "version") != 1 || !"installation_authorization".equals(TokenJson.text(p, "type"))
                || !"EveryArrow".equals(TokenJson.text(p, "issuer"))) throw new AuthorizationException("INVALID_AUTHORIZATION_TYPE");
        Instant issued = TokenJson.instant(p, "issuedAt"), from = TokenJson.instant(p, "validFrom"),
                renew = TokenJson.instant(p, "renewAfter"), expires = TokenJson.instant(p, "expiresAt"), grace = TokenJson.instant(p, "graceUntil");
        long sequence = TokenJson.number(p, "sequence"), replaces = TokenJson.number(p, "replacesSequence");
        if (sequence <= 0 || replaces < 0 || replaces >= sequence || issued.isAfter(now)
                || from.isAfter(renew) || !renew.isBefore(expires) || expires.isAfter(grace)) throw new AuthorizationException("INVALID_AUTHORIZATION_BOUNDS");
        Set<String> scopes = new HashSet<>();
        JsonArray array = p.getAsJsonArray("scopes");
        if (array == null || array.size() == 0) throw new AuthorizationException("INVALID_SCOPE");
        for (JsonElement element : array) {
            if (!element.isJsonPrimitive() || !element.getAsJsonPrimitive().isString()
                    || !Set.of("event_manager", "dittoe").contains(element.getAsString()) || !scopes.add(element.getAsString())) throw new AuthorizationException("INVALID_SCOPE");
        }
        String status = TokenJson.text(p, "status");
        if (!Set.of("active", "revoked").contains(status)) throw new AuthorizationException("INVALID_STATUS");
        LifecycleAction action;
        try { action = LifecycleAction.valueOf(TokenJson.text(p, "action")); }
        catch (IllegalArgumentException ex) { throw new AuthorizationException("INVALID_ACTION"); }
        return new SignedAuthorization(TokenJson.text(p, "customerId"), TokenJson.text(p, "installationId"),
                TokenJson.text(p, "machineKeySha256"), TokenJson.text(p, "entitlementId"), sequence, "revoked".equals(status),
                Set.copyOf(scopes), issued, from, renew, expires, grace, action, TokenJson.text(p, "requestId"), replaces);
    }
    InstallationState state(Instant now) {
        if (revoked) return InstallationState.REVOKED;
        if (now.isBefore(validFrom) || !now.isBefore(graceUntil)) return InstallationState.EXPIRED;
        if (!now.isBefore(expiresAt)) return InstallationState.GRACE;
        if (!now.isBefore(renewAfter)) return InstallationState.RENEWAL_PENDING;
        return InstallationState.ACTIVE;
    }
}
