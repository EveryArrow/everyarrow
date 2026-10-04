package com.everyarrow.utilities.environment;

import org.junit.jupiter.api.Test;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;

class JdbcConfigurationSnapshotTest {
    @Test void rejectsUntrustedSchemaBeforeOpeningAStatement() {
        assertThrows(IllegalArgumentException.class,
                () -> JdbcConfigurationSnapshot.load(null, "event_manager;DROP TABLE x", "engine"));
    }

    @Test void startupSnapshotOverridesCachedFileValuesAndIsImmutable() {
        Environment.reset();
        try {
            Environment.put("SNAPSHOT_TEST_LIMIT", "3");
            assertEquals("3", Environment.getInstance().get("SNAPSHOT_TEST_LIMIT"));
            var snapshot = new JdbcConfigurationSnapshot(2, Map.of("SNAPSHOT_TEST_LIMIT", "7"));
            snapshot.installEnvironment();
            assertEquals("7", Environment.getInstance().get("SNAPSHOT_TEST_LIMIT"));
            assertThrows(UnsupportedOperationException.class, () -> snapshot.values().put("x", "y"));
        } finally { Environment.reset(); }
    }
}
