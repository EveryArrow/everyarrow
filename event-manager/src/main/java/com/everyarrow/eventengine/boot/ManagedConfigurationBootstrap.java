package com.everyarrow.eventengine.boot;

import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;
import com.everyarrow.utilities.environment.JdbcConfigurationSnapshot;
import java.sql.SQLException;
import java.util.Map;
import java.util.HashMap;

/** Optional database snapshot, installed before plugins, adapters and HTTP capture settings. */
public final class ManagedConfigurationBootstrap {
    private static volatile long loadedRevision = -1;
    private static volatile Map<String, String> loadedValues = Map.of();
    private static final Map<String, String> originalProperties = new HashMap<>();

    private ManagedConfigurationBootstrap() { }

    public static synchronized void load() throws SQLException {
        originalProperties.forEach((key, value) -> {
            if (value == null) System.clearProperty(key); else System.setProperty(key, value);
        });
        originalProperties.clear();
        loadedRevision = -1;
        loadedValues = Map.of();
        if (!Boolean.parseBoolean(Environment.getInstance().get("EA_MANAGED_CONFIGURATION_ENABLED", "false"))) {
            return;
        }
        try (var connection = ConnectionPool.getPostgresConnection()) {
            var snapshot = JdbcConfigurationSnapshot.load(connection, "event_manager", "event-manager");
            snapshot.installEnvironment();
            // Plugin context gives JVM properties precedence. A managed setting owns both seams.
            snapshot.values().forEach((key, value) -> {
                originalProperties.put(key, System.getProperty(key));
                System.setProperty(key, value);
            });
            loadedValues = snapshot.values();
            loadedRevision = snapshot.revision();
        }
    }

    public static long loadedRevision() { return loadedRevision; }
    public static Map<String, String> loadedValues() { return loadedValues; }
}
