package com.everyarrow.installation;

import com.google.gson.*;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.util.*;

/** Release-owned trust. No environment/configuration path can replace the authority. */
public final class AuthorityTrust {
    record Key(PublicKey publicKey, Instant from, Instant until) { }
    private final String issuer;
    private final URI endpoint;
    private final Map<String, Key> keys;
    AuthorityTrust(String issuer, URI endpoint, Map<String, Key> keys) {
        this.issuer = Objects.requireNonNull(issuer); this.endpoint = endpoint; this.keys = Map.copyOf(keys);
        if (endpoint != null && (!"https".equals(endpoint.getScheme()) || endpoint.getHost() == null
                || endpoint.getUserInfo() != null || endpoint.getQuery() != null || endpoint.getFragment() != null))
            throw new AuthorizationException("INVALID_AUTHORITY_ENDPOINT");
    }
    public static AuthorityTrust bundled() {
        try (var input = AuthorityTrust.class.getResourceAsStream("/META-INF/everyarrow/installation-authority.json")) {
            if (input == null) throw new AuthorizationException("AUTHORITY_NOT_PROVISIONED");
            JsonObject root = TokenJson.object(new String(input.readNBytes(65537), StandardCharsets.UTF_8));
            if (TokenJson.number(root, "version") != 1) throw new AuthorizationException("UNSUPPORTED_TRUST_VERSION");
            Map<String, Key> keys = new HashMap<>();
            for (JsonElement item : root.getAsJsonArray("keys")) {
                JsonObject k = item.getAsJsonObject(); String kid = TokenJson.text(k, "kid");
                Instant from = TokenJson.instant(k, "validFrom"), until = TokenJson.instant(k, "validUntil");
                if (!until.isAfter(from)) throw new AuthorizationException("INVALID_KEY_WINDOW");
                PublicKey key = KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(TokenJson.text(k, "publicKey"))));
                if (keys.put(kid, new Key(key, from, until)) != null) throw new AuthorizationException("DUPLICATE_KEY_ID");
            }
            URI endpoint = root.get("endpoint").isJsonNull() ? null : URI.create(TokenJson.text(root, "endpoint"));
            return new AuthorityTrust(TokenJson.text(root, "issuer"), endpoint, keys);
        } catch (AuthorizationException ex) { throw ex; }
        catch (Exception ex) { throw new AuthorizationException("INVALID_AUTHORITY_BUNDLE"); }
    }
    public PublicKey key(String id, Instant now) {
        Key key = keys.get(id);
        if (key == null || now.isBefore(key.from()) || !now.isBefore(key.until())) throw new AuthorizationException("UNTRUSTED_KEY");
        return key.publicKey();
    }
    void validateIssuedAt(String id, Instant issuedAt) { key(id, issuedAt); }
    String issuer() { return issuer; }
    URI endpoint() { if (endpoint == null || keys.isEmpty()) throw new AuthorizationException("AUTHORITY_NOT_PROVISIONED"); return endpoint; }
}
