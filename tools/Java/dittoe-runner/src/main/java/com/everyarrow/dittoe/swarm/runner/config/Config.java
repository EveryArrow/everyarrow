package com.everyarrow.dittoe.swarm.runner.config;

import com.google.gson.annotations.SerializedName;

public class Config {
    @SerializedName("provider")
    private String provider;

    @SerializedName("idleMinutes")
    private int idleMinutes;

    @SerializedName("runnerWorkingDirectory")
    private String runnerWorkingDirectory;

    @SerializedName("instrumentationUri")
    private String instrumentationUri;

    @SerializedName("metadataRepositoryUri")
    private String metadataRepositoryUri;

    @SerializedName("pipelineThreads")
    private int pipelineThreads;

    @SerializedName("logStreamInterval")
    private long logStreamInterval;

    @SerializedName("db")
    private DatabaseConfig databaseDetails;

    @SerializedName("amq")
    private AmqConfig activeMqConfig;

    @SerializedName("aws")
    private AwsConfig awsConfig;

    @SerializedName("azure")
    private AzureConfig azureConfig;

    @SerializedName("gcp")
    private GcpConfig gcpConfig;

    @SerializedName("dittoeSwarmTempDirectory")
    private String dittoeSwarmTempDirectory;

    @SerializedName("consoleSocketAddress")
    private String consoleSocketAddress = "";

    @SerializedName("runnerId")
    private String runnerId = "everyarrow-docker-runner";

    @SerializedName("shutdownGraceSeconds")
    private long shutdownGraceSeconds = 300;

    @SerializedName("shutdownTerminationWaitSeconds")
    private long shutdownTerminationWaitSeconds = 15;

    @SerializedName("pipelineExecutionDeadlineSeconds")
    private long pipelineExecutionDeadlineSeconds = 3600;

    @SerializedName("processForcedTerminationWaitSeconds")
    private long processForcedTerminationWaitSeconds = 15;

    @SerializedName("processStreamJoinWaitSeconds")
    private long processStreamJoinWaitSeconds = 5;

    @SerializedName("diagnosticTailCharacters")
    private int diagnosticTailCharacters = 32_768;

    @SerializedName("runnerArtifactRetentionDays")
    private int runnerArtifactRetentionDays = 7;

    @SerializedName("runnerArtifactRetentionCount")
    private int runnerArtifactRetentionCount = 20;

    public long getLogStreamInterval() {
        return logStreamInterval;
    }

    public DatabaseConfig getDatabaseDetails() {
        return databaseDetails;
    }

    public int getPipelineThreads() {
        return pipelineThreads;
    }

    public String getInstrumentationUri() {
        return instrumentationUri;
    }

    public String getMetadataRepositoryUri() {
        return metadataRepositoryUri;
    }

    public AwsConfig getAwsConfig() {
        return awsConfig;
    }

    public AzureConfig getAzureConfig() {
        return azureConfig;
    }

    public GcpConfig getGcpConfig() {
        return gcpConfig;
    }

    public int getIdleMinutes() {
        return idleMinutes;
    }

    public ProviderType getProviderType() {
        return ProviderType.valueOf(provider);
    }

    public AmqConfig getActiveMqConfig() {
        return activeMqConfig;
    }

    public String getRunnerWorkingDirectory() {
        return runnerWorkingDirectory;
    }

    public String getDittoeSwarmTempDirectory() {
        return dittoeSwarmTempDirectory;
    }

    public String getConsoleSocketAddress() {
        return consoleSocketAddress;
    }

    public String getRunnerId() {
        return runnerId == null || runnerId.isBlank()
                ? "everyarrow-docker-runner"
                : runnerId;
    }

    public long getShutdownGraceSeconds() {
        return shutdownGraceSeconds > 0 ? shutdownGraceSeconds : 300;
    }

    public long getShutdownTerminationWaitSeconds() {
        return shutdownTerminationWaitSeconds > 0 ? shutdownTerminationWaitSeconds : 15;
    }

    public long getPipelineExecutionDeadlineSeconds() {
        return pipelineExecutionDeadlineSeconds > 0 ? pipelineExecutionDeadlineSeconds : 3600;
    }

    public long getProcessForcedTerminationWaitSeconds() {
        return processForcedTerminationWaitSeconds > 0 ? processForcedTerminationWaitSeconds : 15;
    }

    public long getProcessStreamJoinWaitSeconds() {
        return processStreamJoinWaitSeconds > 0 ? processStreamJoinWaitSeconds : 5;
    }

    public int getDiagnosticTailCharacters() {
        return diagnosticTailCharacters > 0 ? diagnosticTailCharacters : 32_768;
    }

    public int getRunnerArtifactRetentionDays() {
        return runnerArtifactRetentionDays > 0 ? runnerArtifactRetentionDays : 7;
    }

    public int getRunnerArtifactRetentionCount() {
        return runnerArtifactRetentionCount > 0 ? runnerArtifactRetentionCount : 20;
    }

    public long getDeploymentShutdownAllowanceSeconds() {
        long boundedProcessCleanup = Math.max(
                getShutdownTerminationWaitSeconds(),
                2 * getProcessStreamJoinWaitSeconds());
        return getShutdownGraceSeconds()
                + getShutdownTerminationWaitSeconds()
                + getProcessForcedTerminationWaitSeconds()
                + boundedProcessCleanup
                + (2 * getShutdownTerminationWaitSeconds())
                + 5;
    }
}
