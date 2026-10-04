package com.everyarrow.installation;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.Base64;

/** The existing compact Ed25519 format, shared by entitlement and credit import. */
public final class SignedTokenVerifier {
    private SignedTokenVerifier() { }
    public record Verified(JsonObject payload, String keyId) { }
    public static Verified verify(String token, java.util.function.Function<String, PublicKey> keyResolver) {
        if (token == null || token.length() > 65536) throw new AuthorizationException("INVALID_TOKEN");
        String[] parts = token.split("\\.", -1);
        if (parts.length != 3) throw new AuthorizationException("INVALID_TOKEN");
        try {
            JsonObject header = TokenJson.object(new String(decode(parts[0]), StandardCharsets.UTF_8));
            if (!"Ed25519".equals(TokenJson.text(header, "alg")) || header.has("crit") || header.has("jku") || header.has("jwk"))
                throw new AuthorizationException("UNSUPPORTED_TOKEN_HEADER");
            String kid = TokenJson.text(header, "kid");
            PublicKey key = keyResolver.apply(kid);
            if (key == null) throw new AuthorizationException("UNTRUSTED_KEY");
            Signature verifier = Signature.getInstance("Ed25519");
            verifier.initVerify(key);
            verifier.update((parts[0] + "." + parts[1]).getBytes(StandardCharsets.US_ASCII));
            if (!verifier.verify(decode(parts[2]))) throw new AuthorizationException("INVALID_SIGNATURE");
            return new Verified(TokenJson.object(new String(decode(parts[1]), StandardCharsets.UTF_8)), kid);
        } catch (AuthorizationException ex) { throw ex; }
        catch (Exception ex) { throw new AuthorizationException("INVALID_TOKEN"); }
    }
    static byte[] decode(String value) {
        if (value.isEmpty() || !value.matches("[A-Za-z0-9_-]+")) throw new AuthorizationException("INVALID_BASE64URL");
        byte[] bytes = Base64.getUrlDecoder().decode(value);
        if (!Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(value)) throw new AuthorizationException("INVALID_BASE64URL");
        return bytes;
    }
}
