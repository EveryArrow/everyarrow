package com.everyarrow.installation;

import com.google.gson.JsonObject;
import java.nio.charset.StandardCharsets;

/** For standalone workers or lost-entitlement recovery. Sensitive inputs come from stdin. */
public final class InstallationCli {
    private InstallationCli() { }
    public static void main(String[] args) {
        try {
            if (args.length != 1) throw new AuthorizationException("EXPECTED_INSTALLATION_COMMAND");
            var authorization = InstallationAuthorization.fromEnvironment();
            JsonObject response = switch (args[0]) {
                case "status" -> authorization.status();
                case "deactivate" -> authorization.deactivate();
                case "request" -> prepare(authorization, input());
                case "import" -> authorization.importToken(TokenJson.text(input(), "authorizationToken"));
                case "register-start" -> new InstallationLifecycleClient(authorization).registrationStart(input());
                case "register-verify" -> new InstallationLifecycleClient(authorization).registrationVerify(input());
                case "recovery-start" -> new InstallationLifecycleClient(authorization).recoveryStart(input());
                case "recovery-verify" -> new InstallationLifecycleClient(authorization).recoveryVerify(input());
                case "activate", "renew", "recover", "transfer" -> new InstallationLifecycleClient(authorization).execute(LifecycleAction.valueOf(args[0].toUpperCase(java.util.Locale.ROOT)), input());
                default -> throw new AuthorizationException("UNKNOWN_INSTALLATION_COMMAND");
            };
            System.out.println(response);
        } catch (Exception ex) {
            System.err.println(ex instanceof AuthorizationException denied ? denied.reason() : "INVALID_INSTALLATION_COMMAND");
            System.exit(2);
        }
    }
    private static JsonObject input() throws java.io.IOException {
        byte[] bytes = System.in.readNBytes(65537);
        if (bytes.length > 65536) throw new AuthorizationException("INSTALLATION_INPUT_TOO_LARGE");
        return TokenJson.object(new String(bytes, StandardCharsets.UTF_8));
    }
    private static JsonObject prepare(InstallationAuthorization authorization, JsonObject input) {
        return authorization.prepare(LifecycleAction.valueOf(TokenJson.text(input, "action")),
                input.has("approvalId") ? TokenJson.text(input, "approvalId") : null);
    }
}
