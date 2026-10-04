package com.everyarrow.eventengine.core.services.runtime;

import com.everyarrow.eventengine.spi.handler.ServiceCallHandlerException;
import com.everyarrow.utilities.environment.Environment;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.sql.SQLException;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PostgresHelperSecurityConfigTest {

    @AfterEach
    void resetEnvironment() {
        Environment.reset();
    }

    @Test
    void loopbackDatabaseCanOmitSslForLocalDevelopment() {
        assertFalse(PostgresHelper.resolveSsl("localhost", "", "DB_SSL", ""));
        assertFalse(PostgresHelper.resolveSsl("127.0.0.1", "false", "DB_SSL", ""));
        assertFalse(DatabaseConnectionProvider.resolveSsl("::1", "", "DB_SSL", ""));
    }

    @Test
    void nonLoopbackDatabaseRequiresExplicitSsl() {
        assertThrows(ServiceCallHandlerException.class,
                () -> PostgresHelper.resolveSsl("db.internal", "", "DB_SSL", ""));
        assertThrows(ServiceCallHandlerException.class,
                () -> PostgresHelper.resolveSsl("db.internal", "false", "DB_SSL", ""));
        assertThrows(ServiceCallHandlerException.class,
                () -> DatabaseConnectionProvider.resolveSsl("db.internal", "", "DB_SSL", ""));
    }

    @Test
    void nonLoopbackDatabaseAllowsExplicitSslOrExplicitPlaintextOverride() {
        assertTrue(PostgresHelper.resolveSsl("db.internal", "true", "DB_SSL", ""));
        assertFalse(PostgresHelper.resolveSsl("db.internal", "false", "DB_SSL", "true"));
        assertTrue(DatabaseConnectionProvider.resolveSsl("db.internal", "true", "DB_SSL", ""));
    }

    @Test
    void localEventManagerModeRejectsDatabaseAccessBeforeConnectionConfigurationIsRead() {
        Environment.put("EA_EVENT_MANAGER_MODE", "local");
        Environment.put("DB_HOST", "database-that-must-not-be-contacted.invalid");

        DatabaseConnectionProvider provider = new DatabaseConnectionProvider(Environment.getInstance());

        SQLException error = assertThrows(SQLException.class, provider::getConnection);
        assertTrue(error.getMessage().contains("EA_EVENT_MANAGER_MODE=local"));
    }

    @Test
    void unspecifiedDatabaseUsesTheConfiguredConnectionAndStillEnforcesOperatingMode() {
        Environment.put("EA_EVENT_MANAGER_MODE", "local");
        Environment.put("DB_NAME", "customer_database");
        DatabaseConnectionProvider provider = new DatabaseConnectionProvider(Environment.getInstance());

        SQLException error = assertThrows(SQLException.class, () -> provider.getConnection(null));
        assertTrue(error.getMessage().contains("EA_EVENT_MANAGER_MODE=local"));
        assertThrows(ServiceCallHandlerException.class,
                () -> provider.getConnection("everyarrow_development"));
    }
}
