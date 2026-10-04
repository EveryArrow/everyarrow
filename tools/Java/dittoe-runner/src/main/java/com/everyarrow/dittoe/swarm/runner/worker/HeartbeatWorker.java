package com.everyarrow.dittoe.swarm.runner.worker;

import com.everyarrow.dittoe.swarm.runner.DittoeRunner;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class HeartbeatWorker implements ScheduledWorker {
    private static final Logger logger = LoggerFactory.getLogger(HeartbeatWorker.class);

    private final String pipelineMetadataGroupId;
    private final String pipelineMetadataId;
    private final String groupExecutionId;
    private final String pipelineExecutionId;
    private final String instanceId;

    public HeartbeatWorker(String pipelineMetadataGroupId, String pipelineMetadataId,
            String groupExecutionId, String pipelineExecutionId, String instanceId) {
        this.pipelineMetadataGroupId = pipelineMetadataGroupId;
        this.pipelineMetadataId = pipelineMetadataId;
        this.groupExecutionId = groupExecutionId;
        this.pipelineExecutionId = pipelineExecutionId;
        this.instanceId = instanceId;
    }

    @Override
    public void run() {
        logger.info("Executing {}", this.getWorkerName());
        DittoeRunner.getActiveQueueManager().sendHeartbeat(this.getPipelineMetadataGroupId(),
                this.getPipelineMetadataId(),
                this.groupExecutionId,
                this.pipelineExecutionId,
                this.getInstanceId());
    }

    public String getPipelineMetadataGroupId() {
        return pipelineMetadataGroupId;
    }

    public String getPipelineMetadataId() {
        return pipelineMetadataId;
    }

    public String getInstanceId() {
        return instanceId;
    }

    @Override
    public String getWorkerName() {
        return "HeartbeatWorker";
    }
}
