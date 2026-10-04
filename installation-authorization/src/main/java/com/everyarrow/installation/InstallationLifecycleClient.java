package com.everyarrow.installation;

import com.google.gson.JsonObject;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;

/** Explicit lifecycle requests only. No background usage reporting or customer-selected authority. */
public final class InstallationLifecycleClient {
    private final InstallationAuthorization authorization;
    private final HttpClient http;
    public InstallationLifecycleClient(InstallationAuthorization authorization) {
        this.authorization = java.util.Objects.requireNonNull(authorization);
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NEVER).build();
    }
    public JsonObject registrationStart(JsonObject contact) { return exchange("/installation-authority/v1/start", contact, contact); }
    public JsonObject registrationVerify(JsonObject verification) { return exchange("/installation-authority/v1/verify", verification, verification); }
    public JsonObject recoveryStart(JsonObject accountProof) { return exchange("/installation-authority/v1/recovery/start", accountProof, accountProof); }
    public JsonObject recoveryVerify(JsonObject verification) { return exchange("/installation-authority/v1/recovery/verify", verification, verification); }
    public JsonObject execute(LifecycleAction action, JsonObject accountProof) {
        // Deactivation is effective locally even when the authority is unavailable.
        String approval = accountProof != null && accountProof.has("approvalId") ? TokenJson.text(accountProof, "approvalId") : null;
        JsonObject request = authorization.prepare(action, approval);
        JsonObject response = exchange(action.path(), request, accountProof);
        return authorization.importToken(TokenJson.text(response, "authorizationToken"));
    }
    private JsonObject exchange(String path, JsonObject body, JsonObject accountProof) {
        if (body == null || body.toString().length() > 32768) throw new AuthorizationException("INVALID_LIFECYCLE_REQUEST");
        var uri = authorization.trust().endpoint().resolve(path);
        try {
            String bearer = TokenJson.text(accountProof == null ? new JsonObject() : accountProof, "accessToken");
            if (bearer.indexOf('\r') >= 0 || bearer.indexOf('\n') >= 0) throw new AuthorizationException("INVALID_ACCOUNT_CREDENTIAL");
            JsonObject payload = body.deepCopy(); payload.remove("accessToken");
            HttpRequest request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + bearer)
                    .header("Content-Type", "application/json").header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(payload.toString(), StandardCharsets.UTF_8)).build();
            HttpResponse<byte[]> response = http.send(request, info -> new BoundedResponse());
            if (response.statusCode() != 200) throw new AuthorizationException("AUTHORITY_REQUEST_REJECTED");
            return TokenJson.object(new String(response.body(), StandardCharsets.UTF_8));
        } catch (AuthorizationException ex) { throw ex; }
        catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new AuthorizationException("AUTHORITY_REQUEST_INTERRUPTED"); }
        catch (Exception ex) { throw new AuthorizationException("AUTHORITY_UNAVAILABLE"); }
    }
    private static final class BoundedResponse implements HttpResponse.BodySubscriber<byte[]> {
        private final java.util.concurrent.CompletableFuture<byte[]> result = new java.util.concurrent.CompletableFuture<>();
        private final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        private java.util.concurrent.Flow.Subscription subscription;
        @Override public java.util.concurrent.CompletionStage<byte[]> getBody() { return result; }
        @Override public void onSubscribe(java.util.concurrent.Flow.Subscription value) { subscription = value; value.request(1); }
        @Override public void onNext(java.util.List<java.nio.ByteBuffer> buffers) {
            for (var buffer : buffers) {
                if (buffer.remaining() > 65536 - bytes.size()) {
                    subscription.cancel(); result.completeExceptionally(new AuthorizationException("AUTHORITY_RESPONSE_TOO_LARGE")); return;
                }
                byte[] chunk = new byte[buffer.remaining()]; buffer.get(chunk); bytes.writeBytes(chunk);
            }
            subscription.request(1);
        }
        @Override public void onError(Throwable error) { result.completeExceptionally(error); }
        @Override public void onComplete() { result.complete(bytes.toByteArray()); }
    }
}
