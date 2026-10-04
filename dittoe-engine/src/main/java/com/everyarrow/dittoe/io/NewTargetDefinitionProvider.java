package com.everyarrow.dittoe.io;

import org.everyarrow.dittoe.schema.Resource;
import org.everyarrow.dittoe.schema.DataType;

import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Optional connector capability for defining a target that its selected writer strategy can create.
 */
public interface NewTargetDefinitionProvider {
    Optional<NewTargetDefinition> describeNewTargetDefinition(Class<? extends WriteStrategy> writeStrategyType);

    /** Read-only choices from an initialized connection, separate from static capability description. */
    default java.util.List<String> discoverTargetPropertyOptions(String propertyKey) {
        throw new UnsupportedOperationException("This connector does not expose choices for " + propertyKey);
    }

    /** Target representation for a new field; source metadata is never mutated. */
    default DataType targetDataType(DataType sourceType) {
        return java.util.Objects.requireNonNull(sourceType, "Source datatype is required.");
    }

    default TargetResourceDefinition validateTargetDefinition(
            Class<? extends WriteStrategy> writeStrategyType,
            TargetResourceDefinition definition) {
        NewTargetDefinition targetDefinition = describeNewTargetDefinition(writeStrategyType)
                .orElseThrow(() -> new UnsupportedOperationException(
                        "The selected write strategy does not support defining a new target resource."));
        if (definition == null) {
            throw new IllegalArgumentException("Target resource definition cannot be null.");
        }
        if (definition.resourceName() == null || definition.resourceName().isBlank()) {
            throw new IllegalArgumentException(targetDefinition.resourceNameLabel() + " cannot be blank.");
        }
        if (targetDefinition.resourceNameRules() != null) {
            targetDefinition.resourceNameRules().validate(definition.resourceName(), targetDefinition.resourceNameLabel());
        }
        java.util.List<TargetPropertyDescriptor> properties = new java.util.ArrayList<>(targetDefinition.requiredProperties());
        TargetCreationDefinition creation = targetDefinition.creation();
        if (creation != null) {
            String policy = definition.resourceProperties().get(creation.policyProperty());
            if (policy != null && !policy.isBlank() && !"true".equals(policy) && !"false".equals(policy)) {
                throw new TargetDefinitionException("Create if missing must be true or false.");
            }
            if ("true".equals(policy)) {
                properties.addAll(creation.requiredProperties());
            }
        }
        Set<String> declaredPropertyKeys = new java.util.HashSet<>(properties.stream()
                .map(TargetPropertyDescriptor::key)
                .collect(Collectors.toSet()));
        if (creation != null) {
            declaredPropertyKeys.add(creation.policyProperty());
            creation.requiredProperties().forEach(property -> declaredPropertyKeys.add(property.key()));
        }
        for (String propertyKey : definition.resourceProperties().keySet()) {
            if (!declaredPropertyKeys.contains(propertyKey)) {
                throw new IllegalArgumentException("Target property '" + propertyKey + "' is not declared by the connector.");
            }
        }
        for (TargetPropertyDescriptor property : properties) {
            String value = definition.resourceProperties().get(property.key());
            if (property.required() && (value == null || value.isBlank())) {
                throw new IllegalArgumentException(property.displayName() + " is required.");
            }
            if (property.nameRules() != null && value != null && !value.isEmpty()) {
                property.nameRules().validate(value, property.displayName());
            }
        }
        return definition;
    }

    default Optional<TargetResourceDefinition> suggestTargetDefinition(
            Class<? extends WriteStrategy> writeStrategyType,
            Resource sourceResource) {
        return Optional.empty();
    }
}
