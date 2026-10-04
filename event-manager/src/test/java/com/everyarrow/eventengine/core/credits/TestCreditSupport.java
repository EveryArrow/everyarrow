package com.everyarrow.eventengine.core.credits;
import com.everyarrow.eventengine.boot.Engine;
import com.everyarrow.utilities.environment.Environment;
import java.io.File;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

/** Test-only collaborators isolate old registry/credit tests from installation lifecycle tests. */
public final class TestCreditSupport {
    private TestCreditSupport() { }
    private static String identity(Environment environment) { return environment.get(ExecutionCreditContextResolver.INSTALLATION_ID_CONFIG, "installation-1"); }
    public static ExecutionCreditContextResolver resolver(Environment environment) { return new ExecutionCreditContextResolver(environment, () -> identity(environment)); }
    public static ExecutionCreditHook hook(ExecutionCreditGate gate) { return hook(gate, Environment.getInstance()); }
    public static ExecutionCreditHook hook(ExecutionCreditGate gate, Environment environment) { return new ExecutionCreditHook(gate, environment, () -> identity(environment)); }
    public static Engine engine() { return engine(com.everyarrow.eventengine.core.services.plugins.PluginRootResolver.resolve()); }
    public static Engine engine(File root) { return engine(root, ExecutionCreditGateFactory.create()); }
    public static Engine engine(File root, ExecutionCreditGate gate) { return new Engine(root, gate, scope -> { }, () -> identity(Environment.getInstance())); }
    public static ExecutionLicenseTokenVerifier verifier(Environment environment) {
        return new ExecutionLicenseTokenVerifier(kid -> {
            String key = environment.get(ExecutionLicenseTokenVerifier.PUBLIC_KEY_CONFIG, "");
            if (key == null || key.isBlank()) throw new com.everyarrow.installation.AuthorizationException("VERIFIER_UNAVAILABLE");
            String expected = environment.get(ExecutionLicenseTokenVerifier.KEY_ID_CONFIG, "");
            if (!expected.isBlank() && !expected.equals(kid)) throw new com.everyarrow.installation.AuthorizationException("KEY_ID_MISMATCH");
            try { return KeyFactory.getInstance("Ed25519").generatePublic(new X509EncodedKeySpec(Base64.getDecoder().decode(key))); }
            catch (Exception ex) { throw new IllegalArgumentException("Invalid test key"); }
        });
    }
}
