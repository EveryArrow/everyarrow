package com.everyarrow.dittoe.io;

import java.util.List;

/**
 * Data-only description of a connector's supported new-target inputs.
 *
 * @param resourceNameLabel label for the exact target resource name
 * @param requiredProperties connector-owned target property descriptors
 */
public record NewTargetDefinition(
        String resourceNameLabel,
        List<TargetPropertyDescriptor> requiredProperties,
        ObjectNameRules resourceNameRules,
        TargetCreationDefinition creation,
        FieldNameRules fieldNameRules) {
    public NewTargetDefinition(String label, List<TargetPropertyDescriptor> properties,
            ObjectNameRules rules, TargetCreationDefinition creation) {
        this(label, properties, rules, creation, null);
    }
    public NewTargetDefinition(String label, List<TargetPropertyDescriptor> properties, ObjectNameRules rules) {
        this(label, properties, rules, null);
    }
    public NewTargetDefinition(String resourceNameLabel, List<TargetPropertyDescriptor> requiredProperties) {
        this(resourceNameLabel, requiredProperties, null);
    }
    public NewTargetDefinition {
        resourceNameLabel = resourceNameLabel == null || resourceNameLabel.isBlank()
                ? "Resource"
                : resourceNameLabel;
        requiredProperties = requiredProperties == null ? List.of() : List.copyOf(requiredProperties);
        if (creation != null) {
            boolean declared = false;
            for (TargetPropertyDescriptor property : requiredProperties) {
                if (property.key().equals(creation.resourceProperty())) { declared = true; }
            }
            if (!declared) { throw new IllegalArgumentException("Creation prerequisite must be a declared target property."); }
        }
    }

}
