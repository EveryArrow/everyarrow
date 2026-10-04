package com.everyarrow.eventengine.plugins.console.domain.messaging;

import jakarta.jms.Connection;
import jakarta.jms.JMSException;
import org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory;
import org.apache.activemq.jms.pool.PooledConnectionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Objects;

/**
 * Thread‑safe singleton that owns a shared {@link PooledConnectionFactory}.
 *
 * <p>The pool allocates one logical JMS connection per thread
 * and transparently reconnects when the broker restarts. The pool
 * size defaults to 8 connections (configurable via system properties).</p>
 */
public final class JmsConnectionManager {

    private static final Logger log = LoggerFactory.getLogger(JmsConnectionManager.class);
    private static final JmsConnectionManager INSTANCE = new JmsConnectionManager();

    private final PooledConnectionFactory pool;

    private JmsConnectionManager() {
        JmsConfig cfg = new JmsConfig();
        String brokerUrl = String.format(
            "%s?retryInterval=1000&retryIntervalMultiplier=2&maxRetryInterval=60000&reconnectAttempts=-1",
            cfg.brokerUrl());

        ActiveMQConnectionFactory raw = hasCredentials(cfg)
            ? new ActiveMQConnectionFactory(brokerUrl, cfg.username(), cfg.password())
            : new ActiveMQConnectionFactory(brokerUrl);

        this.pool = new PooledConnectionFactory();
        pool.setConnectionFactory(raw);
        pool.setMaxConnections(
                Integer.parseInt(System.getProperty("jms.pool.maxConnections", "8")));
        log.info("Initialised JMS pooled connection factory (broker={})", cfg.brokerUrl());
    }

        private boolean hasCredentials(JmsConfig cfg) {
        return cfg.username() != null && !cfg.username().isBlank()
            && cfg.password() != null && !cfg.password().isBlank();
        }

    /**
     * Returns the singleton instance of the connection manager.
     */
    public static JmsConnectionManager getInstance() {
        return INSTANCE;
    }

    /**
     * Borrows a JMS connection from the pool.
     * <p>
     * Connections must be closed by the caller; closing simply
     * returns the logical connection to the pool.
     */
    public Connection getConnection() throws JMSException {
        Connection c = pool.createConnection();
        Objects.requireNonNull(c, "JMS connection must not be null");
        return c;
    }

    /**
     * Shutdown hook for graceful termination during application stop.
     */
    public void closeQuietly() {
        try {
            pool.stop();
            log.info("JMS pooled connection factory shut down.");
        } catch (Exception e) {
            log.warn("Failed to shut down JMS pool cleanly: {}", e.getMessage(), e);
        }
    }
}
