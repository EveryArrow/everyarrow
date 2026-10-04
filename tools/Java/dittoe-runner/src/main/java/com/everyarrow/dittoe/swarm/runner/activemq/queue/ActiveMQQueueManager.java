package com.everyarrow.dittoe.swarm.runner.activemq.queue;

import com.everyarrow.dittoe.swarm.runner.DittoeRunner;
import com.everyarrow.dittoe.swarm.runner.config.AmqConfig;
import com.everyarrow.dittoe.swarm.runner.instrumentation.Instrumentation;
import com.everyarrow.dittoe.swarm.runner.manager.queue.MessageType;
import com.everyarrow.dittoe.swarm.runner.manager.queue.CompletionReportException;
import com.everyarrow.dittoe.swarm.runner.manager.queue.QueueManager;
import com.everyarrow.dittoe.swarm.runner.utils.ConfigUtils;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import jakarta.jms.Connection;
import jakarta.jms.DeliveryMode;
import jakarta.jms.JMSException;
import jakarta.jms.Message;
import jakarta.jms.MessageConsumer;
import jakarta.jms.MessageProducer;
import jakarta.jms.Queue;
import jakarta.jms.Session;
import jakarta.jms.TextMessage;
import jakarta.jms.Topic;
import org.apache.activemq.artemis.jms.client.ActiveMQConnectionFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * ActiveMQQueueManager is responsible for handling JMS interactions with
 * ActiveMQ Artemis.
 */
public class ActiveMQQueueManager extends QueueManager {
    private static final Logger logger = LoggerFactory.getLogger(ActiveMQQueueManager.class);

    private final Session consumerSession;
    private final Session producerSession;
    private final Connection connection;
    private final MessageProducer producer;
    private final MessageProducer topic;
    private final String statusQueueName;
    private final CompletionOutbox completionOutbox;
    private final AtomicBoolean accepting = new AtomicBoolean(true);
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile MessageConsumer consumer;
    private volatile boolean completionReplayed;
    private volatile boolean completionReplayedShortLived;
    private volatile String completionReplayedProvider;
    private volatile boolean completionReplayedCleanupConfirmed;

    public ActiveMQQueueManager(AmqConfig config) {
        logger.debug("Entering ActiveMQQueueManager constructor");
        ActiveMQConnectionFactory connectionFactory = new ActiveMQConnectionFactory(
                config.getBrokerUrl(), config.getUserName(), config.getPassword());
        connectionFactory.setInitialConnectAttempts(-1);
        connectionFactory.setReconnectAttempts(-1);
        connectionFactory.setRetryInterval(1_000);
        connectionFactory.setMaxRetryInterval(10_000);
        connectionFactory.setRetryIntervalMultiplier(1.5);

        Connection opened = null;
        try {
            this.connection = connectionFactory.createConnection();
            opened = this.connection;
            this.connection.setExceptionListener(exception -> DittoeRunner.markBrokerDisconnected());
            this.consumerSession = connection.createSession(false, Session.CLIENT_ACKNOWLEDGE);
            this.producerSession = connection.createSession(false, Session.AUTO_ACKNOWLEDGE);
            this.connection.start();

            this.statusQueueName = config.getStatusQueueName();

            Queue queue = producerSession.createQueue(statusQueueName);
            this.producer = producerSession.createProducer(queue);

            Topic topicDest = producerSession.createTopic(config.getTopicName());
            this.topic = producerSession.createProducer(topicDest);
            this.topic.setDeliveryMode(DeliveryMode.PERSISTENT);
            this.completionOutbox = new CompletionOutbox(completionOutboxPath());
            replayPendingCompletion();

            logger.info("Initialized JMS connection: broker={}, statusQueue={}, topic={}",
                    config.getBrokerUrl(), statusQueueName, config.getTopicName());
        } catch (JMSException | RuntimeException e) {
            if (opened != null) {
                try { opened.close(); } catch (JMSException closeFailure) { e.addSuppressed(closeFailure); }
            }
            logger.error("Error initializing JMS connection: {}", e.getMessage(), e);
            throw new RuntimeException("Failed to initialize ActiveMQ connection", e);
        }
        logger.debug("Exiting ActiveMQQueueManager constructor");
    }

    private Path completionOutboxPath() {
        String worker = System.getenv("HOSTNAME");
        if (worker == null || worker.isBlank()) { worker = DittoeRunner.getActiveProvider().getInstanceId(); }
        return Path.of(ConfigUtils.getConfig().getRunnerWorkingDirectory(),
                completionPrefix() + "-worker-" + worker.replaceAll("[^A-Za-z0-9._-]", "_") + ".json");
    }

    private String completionPrefix() {
        String pool = DittoeRunner.getActiveProvider().getInstanceId();
        if (pool == null || pool.isBlank()) { throw new IllegalStateException("Runner identity is missing"); }
        return "dittoe-runner-completion-" + pool.replaceAll("[^A-Za-z0-9._-]", "_");
    }

    private int completionRetryLimit() {
        int limit = Integer.parseInt(com.everyarrow.utilities.environment.Environment.getInstance().get("SWARM_COMPLETION_MAX_REPLAY_ATTEMPTS", "10"));
        if (limit < 1 || limit > 1000) { throw new IllegalArgumentException("Invalid completion retry bound"); }
        return limit;
    }

    private void replayPendingCompletion() throws JMSException {
        try {
            Path root = Path.of(ConfigUtils.getConfig().getRunnerWorkingDirectory());
            List<Path> paths;
            try (var entries = java.nio.file.Files.list(root)) {
                paths = entries.filter(java.nio.file.Files::isRegularFile)
                        .filter(path -> path.getFileName().toString().equals(completionPrefix() + ".json")
                                || (path.getFileName().toString().startsWith(completionPrefix() + "-worker-")
                                && path.getFileName().toString().endsWith(".json")))
                        .sorted().limit(1025).toList();
            }
            if (paths.size() > 1024) { throw new IOException("Completion recovery capacity requires operator review"); }
            for (Path path : paths) {
                java.util.Optional<String> pending = new CompletionOutbox(path).deliver(message -> {
                    recoveredCompletionParameters(message);
                    producer.send(producerSession.createTextMessage(message));
                }, completionRetryLimit());
                if (pending.isEmpty()) { continue; }
                JsonObject params = recoveredCompletionParameters(pending.get());
                boolean cleanupConfirmed = params.has("cleanupConfirmed")
                        && params.get("cleanupConfirmed").getAsBoolean();
                completionReplayedCleanupConfirmed = completionReplayed
                        ? completionReplayedCleanupConfirmed && cleanupConfirmed : cleanupConfirmed;
                completionReplayedShortLived |= params.has("shortLivedInstances")
                        && params.get("shortLivedInstances").getAsBoolean();
                completionReplayedProvider = params.get("instanceProvider").getAsString();
                completionReplayed = true;
                logger.info("Replayed pending pipeline completion after broker reconnect");
            }
        } catch (JMSException e) {
            throw e;
        } catch (IOException e) {
            throw new JMSException("Could not recover pending pipeline completion: " + e.getMessage());
        }
    }

    private JsonObject recoveredCompletionParameters(String message) {
        JsonObject params = JsonParser.parseString(message).getAsJsonObject().getAsJsonObject("params");
        if (params == null || !params.has("instanceProvider")
                || !ConfigUtils.getConfig().getProviderType().name().equals(
                        params.get("instanceProvider").getAsString())) {
            throw new IllegalStateException("Pending completion provider requires operator review");
        }
        return params;
    }

    private void deleteMessage(Message message) {
        logger.debug("Entering deleteMessage()");
        try {
            if (message instanceof TextMessage) {
                String body = ((TextMessage) message).getText();
                message.acknowledge();
                logger.debug("Acknowledged and deleted runner command message");
            } else {
                message.acknowledge();
                logger.debug("Acknowledged and deleted non-text message");
            }
        } catch (JMSException e) {
            logger.error("Failed to delete message: {}", e.getMessage(), e);
        }
        logger.debug("Exiting deleteMessage()");
    }

    @Override
    public synchronized void sendInstanceMessage(MessageType messageType) {
        logger.debug("Entering sendInstanceMessage(type={})", messageType);
        String instanceId = DittoeRunner.getActiveProvider().getInstanceId();
        JsonObject msg = super.buildInstanceMessage(
                messageType,
                ConfigUtils.getConfig().getProviderType().name(),
                instanceId);
        String messageString = msg.toString();

        try {
            TextMessage textMessage = producerSession.createTextMessage(messageString);
            producer.send(textMessage);
            logger.info("Sent instance message [{}] to queue for instanceId={}", messageType, instanceId);
            logger.debug("Message content: {}", messageString);
        } catch (JMSException e) {
            logger.error("Error sending instance message: {}", e.getMessage(), e);
        }
        logger.debug("Exiting sendInstanceMessage()");
    }

    @Override
    public void listen() {
        logger.debug("Entering listen()");
        if (completionReplayed) {
            logger.info("Pending completion was confirmed; applying runner retirement policy");
            DittoeRunner.handleDurableTerminalOutcome(
                    completionReplayedProvider, completionReplayedShortLived, completionReplayedCleanupConfirmed);
            if (DittoeRunner.getLifecycle().isDrainRequested()) {
                return;
            }
        }
        try {
            String queueName = DittoeRunner.getActiveProvider().getInstanceId();
            Queue runnerQueue = consumerSession.createQueue(queueName);
            consumer = consumerSession.createConsumer(runnerQueue);
            DittoeRunner.markBrokerConnected();
            logger.info("Listening for messages on queue '{}'", queueName);

            while (accepting.get() && !DittoeRunner.getLifecycle().isDrainRequested()) {
                Message message = consumer.receive(1_000);
                if (message == null) {
                    continue;
                }
                DittoeRunner.markBrokerConnected();
                if (message instanceof TextMessage textMessage) {
                    String text = textMessage.getText();
                    logger.debug("Received TextMessage: {}", text);
                    JsonObject jsonObject = super.resolveMessage(text);
                    if (jsonObject == null) {
                        logger.warn("Ignored invalid runner command envelope");
                        retryOrDiscardPoison(message, "malformed JSON envelope");
                        continue;
                    }
                    boolean handled = super.handleMessage(jsonObject);
                    logger.debug("handleMessage returned {}", handled);
                    if (handled) {
                        deleteMessage(message);
                        awaitRunnerAvailable();
                    } else {
                        retryOrDiscardPoison(message, "runner temporarily unavailable or command unsupported");
                    }
                } else {
                    logger.warn("Received non-TextMessage of type {}", message.getClass().getSimpleName());
                    deleteMessage(message);
                }
            }
        } catch (JMSException e) {
            if (!accepting.get() || DittoeRunner.getLifecycle().isDrainRequested()) {
                logger.info("ActiveMQ listener stopped for runner drain");
                return;
            }
            logger.error("Error processing messages in listen(): {}", e.getMessage(), e);
            throw new java.lang.IllegalStateException("ActiveMQ listener stopped", e);
        } finally {
            closeConsumerUnchecked();
        }
    }

    private void retryOrDiscardPoison(Message message, String reason) throws JMSException {
        int deliveryCount = message.propertyExists("JMSXDeliveryCount")
                ? message.getIntProperty("JMSXDeliveryCount") : 1;
        int maximumDeliveries = Integer.parseInt(
                com.everyarrow.utilities.environment.Environment.getInstance().get("SWARM_COMMAND_MAX_DELIVERIES", "5"));
        if (RunnerCommandDeliveryPolicy.disposition(deliveryCount, maximumDeliveries)
                == RunnerCommandDeliveryPolicy.Disposition.DISCARD_POISON) {
            logger.error("Discarding poison runner command after {} deliveries: {}", deliveryCount, reason);
            message.acknowledge();
            return;
        }
        logger.warn("Recovering runner command delivery {}/{}: {}",
                deliveryCount, maximumDeliveries, reason);
        consumerSession.recover();
    }

    private void awaitRunnerAvailable() {
        try {
            DittoeRunner.getLifecycle().awaitWorkCompletionOrDrain();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new java.lang.IllegalStateException("Runner queue listener interrupted", e);
        }
    }

    @Override
    public void stopAccepting() {
        if (accepting.compareAndSet(true, false)) {
            logger.info("Stopping new ActiveMQ deliveries for runner drain");
            closeConsumerUnchecked();
        }
    }

    @Override
    public synchronized void sendPipelineCompletedMessage(String pipelineMetadataGroupId,
            String pipelineMetadataId,
            Instrumentation instrumentation,
            boolean shortLivedInstances,
            String pipelineStatus,
            String message) {
        sendPipelineCompletedMessage(pipelineMetadataGroupId, pipelineMetadataId, instrumentation,
                shortLivedInstances, pipelineStatus, message, false);
    }

    @Override
    public synchronized void sendPipelineCompletedMessage(String pipelineMetadataGroupId,
            String pipelineMetadataId, Instrumentation instrumentation, boolean shortLivedInstances,
            String pipelineStatus, String message, boolean cleanupConfirmed) {
        logger.debug("Entering sendPipelineCompletedMessage(groupId={}, metadataId={}, status={}, shortLived={})",
                pipelineMetadataGroupId, pipelineMetadataId, pipelineStatus, shortLivedInstances);

        JsonObject msg = super.buildPipelineCompletedMessage(
                pipelineMetadataGroupId, pipelineMetadataId,
                instrumentation, shortLivedInstances,
                pipelineStatus, message);
        msg.getAsJsonObject("params").addProperty("cleanupConfirmed", cleanupConfirmed);
        String messageString = msg.toString();

        try {
            completionOutbox.save(messageString);
            completionOutbox.deliver(value -> producer.send(producerSession.createTextMessage(value)), completionRetryLimit());
            logger.info("Sent pipeline completed message for metadataId={} status={}", pipelineMetadataId,
                    pipelineStatus);
            logger.debug("Pipeline completed payload: {}", messageString);
        } catch (JMSException | IOException e) {
            logger.error("Error sending pipeline completed message: {}", e.getMessage(), e);
            accepting.set(false);
            closeConsumerUnchecked();
            throw new CompletionReportException(
                    "Pipeline completion is pending durable outbox replay", e);
        }
        logger.debug("Exiting sendPipelineCompletedMessage()");
    }

    @Override
    public synchronized void sendHeartbeat(String pipelineMetadataGroupId,
            String pipelineMetadataId,
            String groupExecutionId,
            String pipelineExecutionId,
            String instanceId) {
        logger.debug("Entering sendHeartbeat(groupId={}, metadataId={}, instanceId={})",
                pipelineMetadataGroupId, pipelineMetadataId, instanceId);

        JsonObject msg = super.buildHeartbeatMessage(pipelineMetadataGroupId, pipelineMetadataId,
                groupExecutionId, pipelineExecutionId, instanceId);
        String messageString = msg.toString();

        try {
            TextMessage textMessage = producerSession.createTextMessage(messageString);
            producer.send(textMessage);
            DittoeRunner.markBrokerConnected();
            logger.debug("Sent heartbeat for metadataId={} at instance {}", pipelineMetadataId, instanceId);
            logger.trace("Heartbeat payload: {}", messageString);
        } catch (JMSException e) {
            DittoeRunner.markBrokerDisconnected();
            logger.error("Error sending heartbeat: {}", e.getMessage(), e);
        }
        logger.debug("Exiting sendHeartbeat()");
    }

    /**
     * Sends a batch of log messages to the dedicated log topic.
     * The message is built using the helper method from QueueManager.
     *
     * @param pipelineGroupExecutionId Unique group execution identifier for the
     *                                 pipeline.
     * @param pipelineMetadataId       Unique identifier for the pipeline.
     * @param pipelineExecutionId      Unique execution identifier for the pipeline.
     * @param logLines                 List of log lines to send in the batch.
     */
    @Override
    public synchronized void sendLogMessage(String pipelineGroupExecutionId,
            String pipelineMetadataId,
            String pipelineExecutionId,
            List<String> logLines) {
        logger.debug("Entering sendLogMessage(groupExecId={}, metadataId={}, executionId={}, logCount={})",
                pipelineGroupExecutionId, pipelineMetadataId, pipelineExecutionId, logLines.size());

        JsonObject logJson = super.buildLogMessage(
                pipelineGroupExecutionId, pipelineMetadataId, pipelineExecutionId, logLines);
        String messageString = logJson.toString();

        try {
            TextMessage textMessage = producerSession.createTextMessage(messageString);
            topic.send(textMessage);
            logger.debug("Sent log batch message with {} lines for metadataId={}", logLines.size(), pipelineMetadataId);
            logger.trace("Log payload: {}", messageString);
        } catch (JMSException e) {
            logger.error("Error sending log batch message: {}", e.getMessage(), e);
        }
        logger.debug("Exiting sendLogMessage()");
    }

    /**
     * Sends an error count message to the dedicated log topic.
     * The message is built using the helper method from QueueManager.
     *
     * @param pipelineGroupExecutionId Unique group execution identifier for the
     *                                 pipeline.
     * @param pipelineMetadataId       Unique identifier for the pipeline.
     * @param pipelineExecutionId      Unique execution identifier for the pipeline.
     * @param errorCount               The current error count.
     */
    @Override
    public synchronized void sendErrorCountMessage(String pipelineGroupExecutionId,
            String pipelineMetadataId,
            String pipelineExecutionId,
            int errorCount) {
        logger.debug("Entering sendErrorCountMessage(groupExecId={}, metadataId={}, executionId={}, errorCount={})",
                pipelineGroupExecutionId, pipelineMetadataId, pipelineExecutionId, errorCount);

        JsonObject errorCountJson = super.buildErrorCountMessage(
                pipelineGroupExecutionId, pipelineMetadataId, pipelineExecutionId, errorCount);
        String messageString = errorCountJson.toString();

        try {
            TextMessage textMessage = producerSession.createTextMessage(messageString);
            topic.send(textMessage);
            logger.debug("Sent error count message with count {} for metadataId={}", errorCount, pipelineMetadataId);
            logger.trace("Error count payload: {}", messageString);
        } catch (JMSException e) {
            logger.error("Error sending error count message: {}", e.getMessage(), e);
        }
        logger.debug("Exiting sendErrorCountMessage()");
    }

    @Override
    public synchronized void shutdown() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        logger.debug("Entering shutdown()");
        accepting.set(false);
        RuntimeException failure = null;
        failure = closeResource("runner consumer", this::closeConsumer, failure);
        failure = closeResource("status producer", producer::close, failure);
        failure = closeResource("log topic producer", topic::close, failure);
        failure = closeResource("consumer JMS session", consumerSession::close, failure);
        failure = closeResource("producer JMS session", producerSession::close, failure);
        failure = closeResource("JMS connection", connection::close, failure);
        if (failure == null) {
            logger.info("JMS resources closed successfully");
        } else {
            throw failure;
        }
        logger.debug("Exiting shutdown()");
    }

    private void closeConsumer() throws JMSException {
        MessageConsumer activeConsumer = consumer;
        consumer = null;
        if (activeConsumer == null) {
            return;
        }
        activeConsumer.close();
    }

    private void closeConsumerUnchecked() {
        try {
            closeConsumer();
        } catch (JMSException e) {
            throw new java.lang.IllegalStateException("Could not close DITTOE Runner queue consumer", e);
        }
    }

    private RuntimeException closeResource(
            String description,
            JmsClose close,
            RuntimeException currentFailure) {
        try {
            close.run();
            return currentFailure;
        } catch (JMSException e) {
            logger.error("Could not close {} during DITTOE Runner shutdown", description, e);
            RuntimeException failure = currentFailure;
            if (failure == null) {
                failure = new java.lang.IllegalStateException("DITTOE Runner JMS cleanup failed");
            }
            failure.addSuppressed(e);
            return failure;
        }
    }

    @FunctionalInterface
    private interface JmsClose {
        void run() throws JMSException;
    }
}
