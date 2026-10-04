package com.everyarrow.eventengine.boot;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.ConfigurationSource;
import org.apache.logging.log4j.core.config.xml.XmlConfiguration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class LoggingConfigurationTest {

    @Test
    void defaultsToInfoForApplicationAndPluginLoggers(@TempDir Path logDirectory) throws Exception {
        String configuration;
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("log4j2.xml")) {
            assertNotNull(input);
            configuration = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        // Keep the real rolling appender inside this test's temporary directory.
        configuration = configuration.replace("${env:EA_LOG_ROOT:-logs}",
                logDirectory.toString().replace('\\', '/').replace("&", "&amp;"));

        LoggerContext context = new LoggerContext("event-manager-logging-defaults-test");
        try (InputStream input = new ByteArrayInputStream(configuration.getBytes(StandardCharsets.UTF_8))) {
            context.start(new XmlConfiguration(context, new ConfigurationSource(input)));
            for (String name : new String[]{
                    "com.everyarrow.eventengine.core.adapters.external.http.RoutedRestServlet",
                    "com.everyarrow.eventengine.plugins.console.processors.ConsoleDispatchHandler",
                    "unconfigured.component"}) {
                var logger = context.getLogger(name);
                assertEquals(Level.INFO, logger.getLevel(), name);
                assertFalse(logger.isDebugEnabled(), name);
                assertFalse(logger.isTraceEnabled(), name);
                assertTrue(logger.isInfoEnabled(), name);
                assertTrue(logger.isWarnEnabled(), name);
                assertTrue(logger.isErrorEnabled(), name);
            }
            assertNotNull(context.getConfiguration().getAppender("Console"));
            assertNotNull(context.getConfiguration().getAppender("EventManagerFile"));
        } finally {
            context.stop();
        }
    }

    @Test
    void writesBelowTheEventManagerComponentDirectory() throws Exception {
        try (InputStream input = getClass().getClassLoader().getResourceAsStream("log4j2.xml")) {
            assertNotNull(input);
            String configuration = new String(input.readAllBytes(), StandardCharsets.UTF_8);

            assertTrue(configuration.contains("${env:EA_LOG_ROOT:-logs}"));
            assertTrue(configuration.contains("${logRoot}/event-manager"));
            assertFalse(configuration.contains("${logRoot}/dittoe"));
        }
    }
}
