package com.everyarrow.dittoe.io;

/**
 * Data-only naming constraints shared by connectors and independent UI panels.
 * Lengths count UTF-16 code units in Java and JavaScript. No normalization or executable regex.
 */
public record ObjectNameRules(int minLength, int maxLength, String allowedCharacters, String message) {
    public ObjectNameRules {
        if (minLength < 0 || maxLength < minLength || maxLength > 4096
                || allowedCharacters == null || allowedCharacters.isEmpty()
                || allowedCharacters.length() > 256 || message == null || message.isBlank()) {
            throw new IllegalArgumentException("Invalid object name rules.");
        }
    }

    public void validate(String value, String label) {
        if (value == null || value.length() < minLength || value.length() > maxLength) {
            throw new TargetDefinitionException(label + ": " + message);
        }
        for (int index = 0; index < value.length(); index++) {
            if (allowedCharacters.indexOf(value.charAt(index)) < 0) {
                throw new TargetDefinitionException(label + ": " + message);
            }
        }
    }
}
