package com.everyarrow.dittoe.swarm.runner.config;

import com.google.gson.annotations.SerializedName;

/**
 * Configuration settings for ActiveMQ Artemis.
 */
public class AmqConfig {
    @SerializedName("brokerUrl")
    private String brokerUrl;

    @SerializedName("queueName")
    private String queueName;

    @SerializedName("statusQueueName")
    private String statusQueueName;

    @SerializedName("userName")
    private String userName;

    @SerializedName("password")
    private String password;

    @SerializedName("topicName")
    private String topicName;

    public String getBrokerUrl() {
        return brokerUrl;
    }

    public String getQueueName() {
        return queueName;
    }

    public String getStatusQueueName() {
        return statusQueueName != null && !statusQueueName.isBlank() ? statusQueueName : queueName;
    }

    public String getUserName() {
        return userName;
    }

    public String getPassword() {
        return password;
    }

    public String getTopicName() {
        return topicName;
    }
}
