package com.everyarrow.eventengine.plugins.console.domain.messaging;

import com.google.gson.JsonElement;
import jakarta.jms.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Publishes JSON messages to a queue.
 *
 * <p>The class is stateless and therefore thread‑safe.
 * Each invocation borrows a connection and creates
 * a short‑lived session/producer (ActiveMQ+JMS 2.0 best practice).
 * The pooled connection keeps this cheap.</p>
 */
public final class QueuePublisher {

    private static final Logger log = LoggerFactory.getLogger(QueuePublisher.class);

    /**
     * Sends the given JSON payload to the specified queue.
     *
     * @param queueName target JMS queue
     * @param json      message body (will be serialised as UTF‑8 text)
     * @throws JMSException         if the broker cannot be reached
     * @throws NullPointerException if any arg is {@code null}
     */
    public void publish(String queueName, JsonElement json) throws JMSException {
        try (Connection conn = JmsConnectionManager.getInstance().getConnection();
             Session ses = conn.createSession(false, Session.AUTO_ACKNOWLEDGE)) {

            Queue queue = ses.createQueue(queueName);
            try (MessageProducer producer = ses.createProducer(queue)) {
                TextMessage msg = ses.createTextMessage(json.toString());
                producer.send(msg);
                log.debug("Sent message to queue '{}': {}", queueName, json);
            }
        }
    }
}
