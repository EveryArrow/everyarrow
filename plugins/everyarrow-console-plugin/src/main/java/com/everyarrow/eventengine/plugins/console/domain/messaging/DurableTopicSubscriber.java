package com.everyarrow.eventengine.plugins.console.domain.messaging;

import jakarta.jms.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Minimal utility for durable topic subscriptions.
 * <p>
 * The caller provides its own {@link MessageListener}.  Auto‑reconnect
 * is handled by the underlying connection pool.
 * </p>
 */
public final class DurableTopicSubscriber implements AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(DurableTopicSubscriber.class);

    private final String topic;
    private final String subscription;
    private final String clientId;
    private final MessageListener listener;

    private Connection connection;
    private Session session;
    private MessageConsumer consumer;

    public DurableTopicSubscriber(String topic,
                                  String subscription,
                                  String clientId,
                                  MessageListener listener) {
        this.topic = topic;
        this.subscription = subscription;
        this.clientId = clientId;
        this.listener = listener;
    }

    /**
     * Opens the connection and starts async delivery.
     */
    public void start() throws JMSException {
        String effectiveTopic = requireValue(topic, "topic");
        String effectiveSubscription = requireValue(subscription, "subscription");
        String effectiveClientId = requireValue(clientId, "clientId");

        connection = JmsConnectionManager.getInstance().getConnection();
        connection.setClientID(effectiveClientId);

        session = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
        Topic t = session.createTopic(effectiveTopic);
        consumer = session.createDurableSubscriber(t, effectiveSubscription);
        consumer.setMessageListener(listener);

        connection.start();
        log.info("Started durable subscription '{}' on topic '{}'", effectiveSubscription, effectiveTopic);
    }

    private String requireValue(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new java.lang.IllegalStateException("DurableTopicSubscriber requires non-blank " + name);
        }
        return value.trim();
    }

    @Override
    public void close() {
        try {
            if (consumer != null) consumer.close();
            if (session != null) session.unsubscribe(subscription);
            if (session != null) session.close();
            if (connection != null) connection.close();
            log.info("Closed durable subscription '{}'", subscription);
        } catch (Exception e) {
            log.warn("Error while closing JMS resources: {}", e.getMessage(), e);
        }
    }
}
