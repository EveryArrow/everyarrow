package com.everyarrow.eventengine.core.services.runtime;

import com.everyarrow.eventengine.core.config.EventManagerOperatingMode;
import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.utilities.db.ConnectionPool;
import com.everyarrow.utilities.environment.Environment;

import java.sql.Connection;
import java.sql.SQLException;

final class DatabaseConnectionProvider {
    static final String ALLOW_PLAINTEXT_DB_CONFIG = "EA_ALLOW_PLAINTEXT_DB";

    private final Environment env;

    DatabaseConnectionProvider() {
        this(Environment.getInstance());
    }

    DatabaseConnectionProvider(Environment env) {
        this.env = env;
    }

    Connection getConnection() throws SQLException {
        requireDatabaseMode();
        requireConfiguredDatabase();
        resolveSsl(runtimeValue("DB_HOST"), runtimeValue("DB_SSL"), "DB_SSL",
                runtimeValue(ALLOW_PLAINTEXT_DB_CONFIG));
        return ConnectionPool.getPostgresConnection();
    }

    Connection getConnection(String dbName) throws SQLException {
        String requested = normalize(dbName);
        String configured = normalize(runtimeValue("DB_NAME"));
        if (!requested.isEmpty() && !configured.equalsIgnoreCase(requested)) {
            throw new ServiceCallHandlerException(
                    "EveryArrow has one configured database. Requested dbName=" + requested
                            + " does not match DB_NAME=" + configured);
        }
        return getConnection();
    }

    private void requireConfiguredDatabase() {
        for (String key : new String[]{"DB_HOST", "DB_NAME", "DB_USERNAME", "DB_PASSWORD"}) {
            if (runtimeValue(key).isEmpty()) {
                throw new ServiceCallHandlerException("Missing database configuration: " + key);
            }
        }
    }

    private void requireDatabaseMode() throws SQLException {
        if (EventManagerOperatingMode.fromEnvironment().isLocal()) {
            throw new SQLException("Database access is disabled while "
                    + EventManagerOperatingMode.CONFIG + "=local");
        }
    }

    static boolean resolveSsl(String host, String sslValue, String configKey, String allowPlaintextValue) {
        String normalizedHost = normalize(host);
        String normalizedSsl = normalize(sslValue);
        boolean loopback = isLoopbackHost(normalizedHost);
        boolean allowPlaintext = Boolean.parseBoolean(normalize(allowPlaintextValue));
        if (normalizedSsl.isEmpty()) {
            if (loopback) {
                return false;
            }
            throw new ServiceCallHandlerException(configKey + " must be explicitly true for non-loopback DB host "
                    + normalizedHost + " or " + ALLOW_PLAINTEXT_DB_CONFIG + "=true must be set");
        }
        boolean useSsl = Boolean.parseBoolean(normalizedSsl);
        if (!useSsl && !loopback && !allowPlaintext) {
            throw new ServiceCallHandlerException(configKey + "=false is not allowed for non-loopback DB host "
                    + normalizedHost + " unless " + ALLOW_PLAINTEXT_DB_CONFIG + "=true is set");
        }
        return useSsl;
    }

    static String normalize(String value) {
        return value == null ? "" : value.trim();
    }

    private String runtimeValue(String key) {
        String configured = env.get(key, "");
        if (configured != null && !configured.isBlank()) {
            return configured.trim();
        }
        String processValue = System.getenv(key);
        return processValue == null ? "" : processValue.trim();
    }

    private static boolean isLoopbackHost(String host) {
        String normalized = normalize(host).toLowerCase();
        return normalized.equals("localhost")
                || normalized.equals("127.0.0.1")
                || normalized.equals("::1")
                || normalized.equals("[::1]");
    }
}
