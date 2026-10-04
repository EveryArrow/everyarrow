package com.everyarrow.eventengine.core.credits;

import com.everyarrow.eventengine.core.hooks.SecurityHook;
import com.everyarrow.eventengine.core.services.runtime.InternalCallMetadata;
import com.everyarrow.eventengine.core.services.runtime.SecurityContext;
import com.everyarrow.eventengine.core.services.runtime.ServiceCall;
import com.everyarrow.utilities.environment.Environment;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Resolves the credit identity and billable/non-billable classification for a ServiceCall.
 */
public final class ExecutionCreditContextResolver {
    public static final String CUSTOMER_ID_CONFIG = "EA_EXECUTION_CUSTOMER_ID";
    public static final String LICENSE_ID_CONFIG = "EA_EXECUTION_LICENSE_ID";
    public static final String INSTALLATION_ID_CONFIG = "EA_EXECUTION_INSTALLATION_ID";

    private final Environment environment;
    private final java.util.function.Supplier<String> installationId;

    public ExecutionCreditContextResolver() {
        this(Environment.getInstance());
    }

    public ExecutionCreditContextResolver(Environment environment) {
        this(environment, () -> com.everyarrow.installation.InstallationAuthorization.fromEnvironment(key -> com.everyarrow.utilities.environment.Environment.getInstance().get(key, null)).installationId());
    }

    public ExecutionCreditContextResolver(Environment environment, java.util.function.Supplier<String> installationId) {
        this.installationId = java.util.Objects.requireNonNull(installationId);
        this.environment = environment == null ? Environment.getInstance() : environment;
    }

    public ExecutionCreditRequest requestFor(ServiceCall call) {
        ExecutionCreditContext context = contextFor(call);
        return new ExecutionCreditRequest(
                ExecutionType.fromServiceCallSource(call == null ? null : call.getSource()),
                call == null ? null : call.getType(),
                context.customerId(),
                context.licenseId(),
                context.installationId(),
                exclusionReasons(call));
    }

    public ExecutionCreditContext contextFor(ServiceCall call) {
        SecurityContext securityContext = call == null ? null : call.getSecurityContext();

        return new ExecutionCreditContext(
                firstNonBlank(securityContext == null ? null : securityContext.getCustomerId(),
                        envString(CUSTOMER_ID_CONFIG)),
                envString(LICENSE_ID_CONFIG),
                runtimeInstallationId());
    }

    public String runtimeInstallationId() { return installationId.get(); }

    Set<ExecutionCreditExclusionReason> exclusionReasons(ServiceCall call) {
        Set<ExecutionCreditExclusionReason> reasons = new LinkedHashSet<>();
        if (call != null && call.getHandler() instanceof com.everyarrow.eventengine.spi.handler.InstallationLifecycleHandler) {
            reasons.add(ExecutionCreditExclusionReason.INSTALLATION_LIFECYCLE_CALL);
        }
        if (trustedInternalCall(call) && Boolean.TRUE.equals(call.getMetadata(SecurityHook.INTERNAL_SECURITY_CALL_METADATA))) {
            reasons.add(ExecutionCreditExclusionReason.INTERNAL_SECURITY_CALL);
        }
        if (trustedInternalCall(call) && Boolean.TRUE.equals(call.getMetadata(InternalCallMetadata.PERCH_LIFECYCLE_CALL))) {
            reasons.add(ExecutionCreditExclusionReason.INTERNAL_PERCH_CALL);
        }
        if (trustedInternalCall(call)
                && (Boolean.TRUE.equals(call.getMetadata(InternalCallMetadata.INSTALLATION_HEALTH_PROBE))
                || Boolean.TRUE.equals(call.getMetadata(InternalCallMetadata.INSTALLATION_COMPLETION_CALL)))) {
            reasons.add(ExecutionCreditExclusionReason.CONTROL_CALL);
        }
        if (call != null) {
            switch (call.getExecutionContext().usagePurpose()) {
                case AUTHORING -> reasons.add(ExecutionCreditExclusionReason.AUTHORING_CALL);
                case CONTROL -> reasons.add(ExecutionCreditExclusionReason.CONTROL_CALL);
                case DELEGATED_EXECUTION -> reasons.add(ExecutionCreditExclusionReason.DELEGATED_EXECUTION_CALL);
                case OPERATION -> { }
            }
        }
        return reasons;
    }

    private boolean trustedInternalCall(ServiceCall call) {
        return call != null
                && call.getSource() == com.everyarrow.eventengine.core.services.runtime.ServiceCallSource.INTERNAL
                && call.getSecurityContext() != null && call.getSecurityContext().isAuthenticated();
    }

    private String envString(String key) {
        return key == null ? null : trimToNull(environment.get(key, ""));
    }

    private String firstNonBlank(String... values) {
        if (values == null) {
            return null;
        }
        for (String value : values) {
            String trimmed = trimToNull(value);
            if (trimmed != null) {
                return trimmed;
            }
        }
        return null;
    }

    private String trimToNull(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

}
