package com.everyarrow.dittoe.io;

/**
 * Describes one connector-owned input used to define a new target resource.
 */
public record TargetPropertyDescriptor(
        String key,
        String displayName,
        TargetPropertyInputType inputType,
        boolean required,
        ObjectNameRules nameRules) {
    public TargetPropertyDescriptor(String key, String displayName, TargetPropertyInputType inputType, boolean required) {
        this(key, displayName, inputType, required, null);
    }
    public TargetPropertyDescriptor {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Target property key cannot be blank.");
        }
        if (displayName == null || displayName.isBlank()) {
            throw new IllegalArgumentException("Target property display name cannot be blank.");
        }
        inputType = inputType == null ? TargetPropertyInputType.TEXT : inputType;
    }
}
