package com.everyarrow.dittoe.swarm.runner.retirement;

import com.everyarrow.dittoe.swarm.runner.config.ProviderType;

import java.util.Locale;
import java.util.Objects;

/** Provider-specific behavior after provider-neutral execution and draining. */
public final class RunnerRetirementPolicy {
    public enum Decision {
        RETURN_TO_CAPACITY,
        DRAIN_AND_RETIRE,
        QUARANTINE
    }

    @FunctionalInterface
    public interface RetirementAction {
        void run() throws Exception;
    }

    private final ProviderType provider;
    private final boolean ownedShortLivedHost;
    private final RetirementAction retirementAction;

    private RunnerRetirementPolicy(
            ProviderType provider,
            boolean ownedShortLivedHost,
            RetirementAction retirementAction) {
        this.provider = provider;
        this.ownedShortLivedHost = ownedShortLivedHost;
        this.retirementAction = retirementAction;
    }

    public static RunnerRetirementPolicy forProvider(
            ProviderType provider,
            RetirementAction ec2RetirementAction) {
        Objects.requireNonNull(provider, "provider");
        return switch (provider) {
            case DOCKER -> new RunnerRetirementPolicy(provider, false, () -> { });
            case EC2 -> new RunnerRetirementPolicy(
                    provider, true, Objects.requireNonNull(ec2RetirementAction, "ec2RetirementAction"));
            default -> throw new IllegalArgumentException(
                    "Unsupported DITTOE runner retirement provider: " + provider);
        };
    }

    public void validateExecutionOwnership(String commandProvider, boolean shortLived) {
        ProviderType declared;
        try {
            declared = ProviderType.valueOf(commandProvider.trim().toUpperCase(Locale.ROOT));
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Runner command has an unsupported provider", e);
        }
        if (declared != provider) {
            throw new IllegalArgumentException(
                    "Runner command provider " + declared + " does not match configured provider " + provider);
        }
        if (shortLived != ownedShortLivedHost) {
            throw new IllegalArgumentException(
                    "Runner command short-lived ownership does not match configured provider " + provider);
        }
    }

    public Decision afterDurableOutcome(boolean cleanupConfirmed) {
        if (!cleanupConfirmed) {
            return Decision.QUARANTINE;
        }
        return ownedShortLivedHost ? Decision.DRAIN_AND_RETIRE : Decision.RETURN_TO_CAPACITY;
    }

    public void completeDrain() throws Exception {
        retirementAction.run();
    }

    public ProviderType provider() {
        return provider;
    }
}
