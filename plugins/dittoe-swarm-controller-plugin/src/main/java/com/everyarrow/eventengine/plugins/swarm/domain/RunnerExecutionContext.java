package com.everyarrow.eventengine.plugins.swarm.domain;

import com.everyarrow.utilities.environment.Environment;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import java.util.Locale;

/**
 * Resolved, non-secret execution placement for one DITTOE group run.
 *
 * <p>The pipeline metadata group remains placement-neutral. This value is
 * resolved at execution start, copied into Perch execution metadata, and
 * propagated unchanged to every pipeline in the run.</p>
 */
public record RunnerExecutionContext(
        Provider provider,
        String runnerRelease,
        String artifactSha256,
        String runtimeReference) {

    public enum Provider {
        DOCKER,
        EC2
    }

    public static RunnerExecutionContext resolve(JsonObject params, Environment environment) {
        JsonObject persisted = params != null
                && params.has("execution_context")
                && params.get("execution_context").isJsonObject()
                ? params.getAsJsonObject("execution_context")
                : null;
        String requested = firstText(params,
                "runner_provider", "runnerProvider", "execution_provider", "executionProvider");
        String persistedProvider = firstText(persisted, "provider");
        if (!isBlank(requested) && !isBlank(persistedProvider)
                && !requested.equalsIgnoreCase(persistedProvider)) {
            throw new IllegalArgumentException(
                    "Runner provider does not match the persisted Perch execution context");
        }
        String configuredDefault = environment.get("SWARM_RUNNER_PROVIDER");
        String selected = !isBlank(persistedProvider)
                ? persistedProvider
                : (isBlank(requested) ? configuredDefault : requested);
        if (isBlank(selected)) {
            throw new IllegalStateException(
                    "A DITTOE runner provider is required; select DOCKER or EC2, or configure SWARM_RUNNER_PROVIDER");
        }

        Provider provider;
        try {
            provider = Provider.valueOf(selected.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException invalidProvider) {
            throw new IllegalArgumentException(
                    "Unsupported DITTOE runner provider '" + selected + "'; expected DOCKER or EC2",
                    invalidProvider);
        }

        String runtimeReference;
        if (provider == Provider.DOCKER) {
            runtimeReference = persisted == null
                    ? null
                    : firstText(persisted, "runner_pool_id");
            if (isBlank(runtimeReference)) {
                runtimeReference = require(environment, "SWARM_DOCKER_RUNNER_ID", "DOCKER runner pool");
            }
        } else {
            runtimeReference = persisted == null ? null : firstText(persisted, "ami_id");
            if (isBlank(runtimeReference)) {
                runtimeReference = require(environment, "SWARM_EC2_AMI_ID", "EC2 runner AMI");
            }
            require(environment, "SWARM_EC2_SECURITY_GROUP", "EC2 security group");
        }

        return new RunnerExecutionContext(
                provider,
                persisted == null
                        ? trimToNull(environment.get("EVERYARROW_RELEASE_VERSION"))
                        : firstText(persisted, "runner_release"),
                persisted == null
                        ? trimToNull(environment.get("DITTOE_RUNNER_ARTIFACT_SHA256"))
                        : firstText(persisted, "artifact_sha256"),
                runtimeReference);
    }

    public static JsonArray configuredProviders(Environment environment) {
        JsonArray providers = new JsonArray();
        if (!isBlank(environment.get("SWARM_DOCKER_RUNNER_ID"))) {
            providers.add(providerDescription(Provider.DOCKER,
                    Provider.DOCKER.name().equalsIgnoreCase(environment.get("SWARM_RUNNER_PROVIDER"))));
        }
        if (!isBlank(environment.get("SWARM_EC2_AMI_ID"))
                && !isBlank(environment.get("SWARM_EC2_SECURITY_GROUP"))) {
            providers.add(providerDescription(Provider.EC2,
                    Provider.EC2.name().equalsIgnoreCase(environment.get("SWARM_RUNNER_PROVIDER"))));
        }
        return providers;
    }

    public void applyTo(JsonObject params) {
        params.addProperty("runner_provider", provider.name());
        params.add("execution_context", toJson());
    }

    public JsonObject toJson() {
        JsonObject context = new JsonObject();
        context.addProperty("provider", provider.name());
        if (!isBlank(runnerRelease)) {
            context.addProperty("runner_release", runnerRelease);
        }
        if (!isBlank(artifactSha256)) {
            context.addProperty("artifact_sha256", artifactSha256);
        }
        if (provider == Provider.DOCKER) {
            context.addProperty("runner_pool_id", runtimeReference);
        } else {
            context.addProperty("ami_id", runtimeReference);
        }
        return context;
    }

    private static JsonObject providerDescription(Provider provider, boolean isDefault) {
        JsonObject description = new JsonObject();
        description.addProperty("provider", provider.name());
        description.addProperty("available", true);
        description.addProperty("default", isDefault);
        return description;
    }

    private static String require(Environment environment, String key, String description) {
        String value = trimToNull(environment.get(key));
        if (value == null) {
            throw new IllegalStateException(description + " is not configured (missing " + key + ")");
        }
        return value;
    }

    private static String firstText(JsonObject object, String... keys) {
        if (object == null) {
            return null;
        }
        for (String key : keys) {
            if (object.has(key) && !object.get(key).isJsonNull() && object.get(key).isJsonPrimitive()) {
                String value = trimToNull(object.get(key).getAsString());
                if (value != null) {
                    return value;
                }
            }
        }
        return null;
    }

    private static String trimToNull(String value) {
        if (value == null || value.trim().isEmpty()) {
            return null;
        }
        return value.trim();
    }

    private static boolean isBlank(String value) {
        return trimToNull(value) == null;
    }
}
