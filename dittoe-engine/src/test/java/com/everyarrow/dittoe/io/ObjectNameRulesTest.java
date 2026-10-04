package com.everyarrow.dittoe.io;

import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import static org.junit.jupiter.api.Assertions.*;

class ObjectNameRulesTest {
    @Test
    void ancestorEnforcesObjectAndPropertyRulesWithoutUniversalHyphenBan() {
        ObjectNameRules rules = new ObjectNameRules(1, 5, "abc-", "Use a, b, c or hyphens, up to five characters.");
        NewTargetDefinitionProvider connector = strategy -> Optional.of(new NewTargetDefinition(
                "Object", List.of(new TargetPropertyDescriptor("scope", "Scope", TargetPropertyInputType.TEXT, true, rules)), rules));
        assertDoesNotThrow(() -> connector.validateTargetDefinition(null,
                new TargetResourceDefinition("a-b", Map.of("scope", "abc"))));
        assertThrows(TargetDefinitionException.class, () -> connector.validateTargetDefinition(null,
                new TargetResourceDefinition("abcdef", Map.of("scope", "abc"))));
        assertThrows(TargetDefinitionException.class, () -> connector.validateTargetDefinition(null,
                new TargetResourceDefinition("abc", Map.of("scope", "a/b"))));
    }

    @Test
    void invalidRuleDescriptorsFailAtConstruction() {
        assertThrows(IllegalArgumentException.class, () -> new ObjectNameRules(2, 1, "a", "message"));
        assertThrows(IllegalArgumentException.class, () -> new ObjectNameRules(0, 5000, "a", "message"));
    }
}
