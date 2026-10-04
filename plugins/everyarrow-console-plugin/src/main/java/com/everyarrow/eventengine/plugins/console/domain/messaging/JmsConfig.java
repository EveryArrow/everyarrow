package com.everyarrow.eventengine.plugins.console.domain.messaging;

import com.everyarrow.utilities.environment.Environment;

/**
 * Immutable value object holding all broker credentials.
 *
 * <p>Reads secrets from environment variables once at startup and
 * exposes simple accessors.  Centralising this logic keeps broker
 * credentials out of business code and facilitates future migration
 * to a more sophisticated configuration system.</p>
 */
public final class JmsConfig {

    private final String brokerUrl;
    private final String username;
    private final String password;

    /**
     * Loads mandatory environment variables.
     */
    public JmsConfig() {
        this.brokerUrl = Environment.getInstance().get("JMS_BROKER_URL");
        this.username = Environment.getInstance().get("JMS_USERNAME");
        this.password = Environment.getInstance().get("JMS_PASSWORD");
    }

    public String brokerUrl() {
        return brokerUrl;
    }

    public String username() {
        return username;
    }

    public String password() {
        return password;
    }
}
