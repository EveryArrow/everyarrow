package com.everyarrow.dittoe.swarm.runner.utils;

import com.everyarrow.dittoe.swarm.runner.config.Config;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.FileReader;
import java.io.IOException;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import java.util.Properties;
import com.everyarrow.utilities.environment.JdbcConfigurationSnapshot;

/**
 * Utility class for loading configuration settings from a JSON file.
 */
public class ConfigUtils {
    private static final String CONFIG_FILE = "dittoe-runner.json";
    private static Config config;
    private static Map<String, String> managedEngineEnvironment = Map.of();

    // Private constructor to prevent instantiation
    private ConfigUtils() {
    }

    public static void load() throws IOException {
        load(true);
    }

    public static void load(boolean useManagedConfiguration) throws IOException {
        managedEngineEnvironment = Map.of();
        try (FileReader fileReader = new FileReader(CONFIG_FILE)) {
            JsonObject jsonObject = JsonParser.parseReader(fileReader).getAsJsonObject();
            ConfigUtils.config = Utils.getGsonInstance().fromJson(jsonObject, Config.class);
            if (useManagedConfiguration && Boolean.parseBoolean(System.getenv("EA_MANAGED_CONFIGURATION_ENABLED"))) {
                loadManagedConfiguration(jsonObject);
            }
        }
    }

    private static void loadManagedConfiguration(JsonObject json) throws IOException {
        var db = config.getDatabaseDetails();
        Properties properties = new Properties();
        properties.setProperty("user", db.getUsername());
        properties.setProperty("password", db.getPassword());
        properties.setProperty("sslmode", System.getenv().getOrDefault("DB_SSL_MODE", "verify-full"));
        properties.setProperty("connectTimeout", "10");
        String url = "jdbc:postgresql://" + db.getServerName() + ":" + db.getPortNumber() + "/" + db.getDatabaseName();
        try (var connection = DriverManager.getConnection(url, properties)) {
            connection.setAutoCommit(false);
            connection.setTransactionIsolation(java.sql.Connection.TRANSACTION_REPEATABLE_READ);
            var runner = JdbcConfigurationSnapshot.load(connection, "event_manager", "runner");
            for (var value : runner.values().entrySet()) {
                if (!value.getKey().matches("Config\\.[A-Za-z]+")) throw new IOException("Unsupported managed Runner field");
                json.addProperty(value.getKey().substring("Config.".length()), Long.parseLong(value.getValue()));
            }
            JdbcConfigurationSnapshot.load(connection, "event_manager", "runner-env").installEnvironment();
            managedEngineEnvironment = JdbcConfigurationSnapshot.load(connection, "event_manager", "engine").values();
            ConfigUtils.config = Utils.getGsonInstance().fromJson(json, Config.class);
            connection.commit();
        } catch (SQLException | IllegalArgumentException failure) {
            // Do not silently execute with stale settings when managed configuration is enabled.
            throw new IOException("Unable to load managed Runner configuration", failure);
        }
    }

    public static Map<String, String> managedEngineEnvironment() { return managedEngineEnvironment; }

    /**
     * Gets the loaded configuration.
     *
     * @return The loaded configuration.
     */
    public static Config getConfig() {
        return config;
    }

    /**
     * Setter for testing. Allows injecting a Config without reading from disk.
     * Not intended for production use.
     */
    public static void setConfig(Config cfg) {
        config = cfg;
    }
}
