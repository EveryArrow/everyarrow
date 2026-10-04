/*
 * Copyright (c) 2026 EveryArrow, Inc.
 *
 * Licensed under the Apache License, Version 2.0.
 */

package com.everyarrow.utilities.db;

import com.everyarrow.utilities.environment.Environment;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;

/**
 * Shared connection pool for the one configured EveryArrow database.
 */
public final class ConnectionPool {

    private static volatile HikariDataSource defaultDataSource;

    private ConnectionPool() { }

    private static HikariDataSource getDefaultDataSource() {
        if (defaultDataSource == null) {
            synchronized (ConnectionPool.class) {
                if (defaultDataSource == null) {
                    defaultDataSource = createPoolFor(
                            Environment.getInstance().get("DB_NAME")
                    );
                }
            }
        }
        return defaultDataSource;
    }

    /** Connects to the database named by {@code DB_NAME}. */
    public static Connection getPostgresConnection() throws SQLException {
        return getDefaultDataSource().getConnection();
    }

    /** Alias for callers using the generic connection-pool contract. */
    public static Connection getConnection() throws SQLException {
        return getPostgresConnection();
    }
    private static HikariDataSource createPoolFor(String dbName) {
        String host = Environment.getInstance().get("DB_HOST");
        String port = Environment.getInstance().get("DB_PORT", "5432");
        String user = Environment.getInstance().get("DB_USERNAME");
        String pass = Environment.getInstance().get("DB_PASSWORD");
        String sslMode = resolveSslMode(host, Environment.getInstance().get("DB_SSL_MODE"));
        String poolSize = Environment.getInstance().get("DB_POOL_SIZE", "10");

        Objects.requireNonNull(host, "DB_HOST not set");
        Objects.requireNonNull(user, "DB_USERNAME not set");
        Objects.requireNonNull(pass, "DB_PASSWORD not set");

        String jdbcUrl = buildJdbcUrl(host, port, dbName, sslMode);

        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(jdbcUrl);
        config.setUsername(user);
        config.setPassword(pass);
        config.setDriverClassName("org.postgresql.Driver");

        config.setMaximumPoolSize(Integer.parseInt(poolSize));
        config.setMinimumIdle(1);
        config.setIdleTimeout(60000);
        config.setConnectionTimeout(30000);
        config.setPoolName("EA-DB-" + dbName);

        return new HikariDataSource(config);
    }
    /**
     * Validates a caller's expected database name without creating another pool.
     */
    public static Connection getPostgresConnection(String dbName) throws SQLException {
        String configuredName = Environment.getInstance().get("DB_NAME");
        validateDatabaseName(dbName, configuredName);
        return getPostgresConnection();
    }

    static void validateDatabaseName(String requestedName, String configuredName) {
        if (requestedName != null
                && !requestedName.isBlank()
                && !requestedName.trim().equalsIgnoreCase(configuredName)) {
            throw new IllegalArgumentException(
                    "EveryArrow has one configured database. Requested dbName=" + requestedName.trim()
                            + " does not match DB_NAME=" + configuredName);
        }
    }

    static String buildJdbcUrl(String host, String port, String dbName, String sslMode) {
        return String.format(
                "jdbc:postgresql://%s:%s/%s?sslmode=%s",
                host, port, dbName, sslMode
        );
    }

    static String resolveSslMode(String host, String configuredSslMode) {
        if (configuredSslMode == null || configuredSslMode.isBlank()) {
            return "verify-full";
        }

        String sslMode = configuredSslMode.trim();
        if ("disable".equalsIgnoreCase(sslMode) && !isLocalHost(host)) {
            throw new IllegalArgumentException("DB_SSL_MODE=disable is allowed only for localhost or loopback hosts.");
        }
        return sslMode;
    }

    static boolean isLocalHost(String host) {
        if (host == null) {
            return false;
        }
        String normalized = host.trim().toLowerCase();
        return "localhost".equals(normalized)
                || "127.0.0.1".equals(normalized)
                || "::1".equals(normalized)
                || normalized.startsWith("127.");
    }

    public static void closeAll() {
        if (defaultDataSource != null) {
            try { defaultDataSource.close(); } catch (Exception ignored) {}
            defaultDataSource = null;
        }
    }
}
