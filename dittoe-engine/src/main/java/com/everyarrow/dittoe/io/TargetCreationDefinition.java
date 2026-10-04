package com.everyarrow.dittoe.io;

import java.util.List;

/** Explicit opt-in creation of a prerequisite identified by a target property. */
public record TargetCreationDefinition(String policyProperty, String resourceProperty,
                                       List<TargetPropertyDescriptor> requiredProperties) {
    public TargetCreationDefinition {
        if (policyProperty == null || policyProperty.isBlank() || resourceProperty == null || resourceProperty.isBlank()) {
            throw new IllegalArgumentException("Creation requires policy and resource property keys.");
        }
        requiredProperties = List.copyOf(requiredProperties);
    }
}
