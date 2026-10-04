package com.everyarrow.dittoe.io;

import java.util.Objects;
import java.util.regex.Pattern;

/** Connector-owned character rules for new target fields, independent of length and reserved names. */
public record FieldNameRules(String allowedCharacterPattern) {
    public FieldNameRules {
        Objects.requireNonNull(allowedCharacterPattern, "allowedCharacterPattern");
        Pattern.compile(allowedCharacterPattern);
    }

    public void validate(String name) {
        Objects.requireNonNull(name, "name");
        Pattern allowed = Pattern.compile(allowedCharacterPattern);
        for (int offset = 0; offset < name.length();) {
            int character = name.codePointAt(offset);
            if (!allowed.matcher(new String(Character.toChars(character))).matches()) {
                throw new TargetDefinitionException("Target field contains a character the connector does not allow: " + name);
            }
            offset += Character.charCount(character);
        }
    }
}
