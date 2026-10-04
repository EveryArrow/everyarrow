#cloud-boothook
#!/bin/bash
set -e

BOOTHOOK_LOG=/var/log/dittoe-boothook.log
_ts() { echo "[$(date -u '+%H:%M:%S')] $*" | tee -a $BOOTHOOK_LOG; }
_ts "=== boothook START ==="

AWS_DEFAULT_REGION=$(ec2-metadata --region | sed 's/region: //')
export AWS_DEFAULT_REGION

RUNNER_DIR=/home/ec2-user/dittoe-runner

# Variables injected by SwarmProvisioningHandler
amqPrivateIp='%AMQ_HOST%'
amqPort='%AMQ_PORT%'
amqQueueName='%AMQ_QUEUE_NAME%'
amqStatusQueueName='%AMQ_STATUS_QUEUE_NAME%'
amqUserName='%AMQ_USERNAME%'
amqPassword='%AMQ_PASSWORD%'
amqTopicName='%AMQ_TOPIC_NAME%'

REGION_NAME='%REGION_NAME%'
S3_BUCKET_NAME='%S3_BUCKET_NAME%'
INSTRUMENTATION_URI='%INSTRUMENTATION_URI%'
METADATA_REPOSITORY_URI='%METADATA_REPOSITORY_URI%'
PIPELINE_THREADS='%PIPELINE_THREADS%'
SECRET_KEY='%SECRET_KEY%'
LOG_STREAM_INTERVAL='%LOG_STREAM_INTERVAL%'

DB_USERNAME='%DB_USERNAME%'
DB_PASSWORD='%DB_PASSWORD%'
DB_SERVER_NAME='%DB_SERVER_NAME%'
DB_PORT_NUMBER='%DB_PORT_NUMBER%'
DB_DATABASE_NAME='%DB_DATABASE_NAME%'

DITTOE_SWARM_TEMP_DIRECTORY='%DITTOE_SWARM_TEMP_DIRECTORY%'

EFS_FILE_SYSTEM_ID='%EFS_FILE_SYSTEM_ID%'
EFS_MOUNT_POINT='%EFS_MOUNT_POINT%'
EFS_ACCESS_POINT_ID='%EFS_ACCESS_POINT_ID%'

CONSOLE_SERVICE_HOST='%CONSOLE_SERVICE_HOST%'
CONSOLE_SERVICE_LOG_PORT='%CONSOLE_SERVICE_LOG_PORT%'

INSTANCE_ID=""
if command -v curl >/dev/null 2>&1; then
   TOKEN=$(curl -sS -X PUT "http://169.254.169.254/latest/api/token" \
      -H "X-aws-ec2-metadata-token-ttl-seconds: 21600" || true)
   if [ -n "$TOKEN" ]; then
      INSTANCE_ID=$(curl -sS -H "X-aws-ec2-metadata-token: $TOKEN" \
         http://169.254.169.254/latest/meta-data/instance-id || true)
   else
      INSTANCE_ID=$(curl -sS http://169.254.169.254/latest/meta-data/instance-id || true)
   fi
fi

if [ -z "$INSTANCE_ID" ] && command -v ec2-metadata >/dev/null 2>&1; then
   INSTANCE_ID=$(ec2-metadata --instance-id 2>/dev/null | sed 's/instance-id: //')
fi

if [ -n "$INSTANCE_ID" ]; then
   amqQueueName="$INSTANCE_ID"
   _ts "step: resolved runner queue from instance id: $amqQueueName"
else
   _ts "step: instance id unavailable, using configured runner queue: $amqQueueName"
fi

# Mount EFS
_ts 'step: mount EFS'
mkdir -p $EFS_MOUNT_POINT || true
timeout 30 mount -t efs -o tls,accesspoint=$EFS_ACCESS_POINT_ID $EFS_FILE_SYSTEM_ID:/ $EFS_MOUNT_POINT || true
chmod 777 $EFS_MOUNT_POINT || true

# Inject config into dittoe-runner.json via jq
_ts 'step: jq config injection'
jq --arg amqPrivateIp "$amqPrivateIp" \
   --arg amqQueueName "$amqQueueName" \
   --arg amqStatusQueueName "$amqStatusQueueName" \
   --arg amqUserName "$amqUserName" \
   --arg amqPassword "$amqPassword" \
   --arg amqPort "$amqPort" \
   --arg amqTopicName "$amqTopicName" \
   --arg regionName "$REGION_NAME" \
   --arg s3BucketName "$S3_BUCKET_NAME" \
   --arg instrumentationUri "$INSTRUMENTATION_URI" \
   --arg metadataRepositoryUri "$METADATA_REPOSITORY_URI" \
   --arg pipelineThreads "$PIPELINE_THREADS" \
   --arg dbUserName "$DB_USERNAME" \
   --arg dbPassword "$DB_PASSWORD" \
   --arg dbServerName "$DB_SERVER_NAME" \
   --arg dbPortNumber "$DB_PORT_NUMBER" \
   --arg dbDatabaseName "$DB_DATABASE_NAME" \
   --arg secretKey "$SECRET_KEY" \
   --arg logStreamInterval "$LOG_STREAM_INTERVAL" \
   --arg dittoeSwarmTempDirectory "$DITTOE_SWARM_TEMP_DIRECTORY" \
   --arg consoleServiceHost "$CONSOLE_SERVICE_HOST" \
   '.amq.brokerUrl = "tcp://" + $amqPrivateIp + ":" + $amqPort |
    .amq.queueName = $amqQueueName |
      .amq.statusQueueName = $amqStatusQueueName |
    .amq.userName = $amqUserName |
    .amq.password = $amqPassword |
    .amq.topicName = $amqTopicName |
    .aws.regionName = $regionName |
    .aws.s3BucketName = $s3BucketName |
    .instrumentationUri = $instrumentationUri |
    .metadataRepositoryUri = $metadataRepositoryUri |
    .pipelineThreads = $pipelineThreads |
    .logStreamInterval = ($logStreamInterval|tonumber) |
   .dittoeSwarmTempDirectory = $dittoeSwarmTempDirectory |
   .consoleSocketAddress = $consoleServiceHost |
    .db.username = $dbUserName |
    .db.password = $dbPassword |
    .db.serverName = $dbServerName |
    .db.portNumber = ($dbPortNumber|tonumber) |
    .db.databaseName = $dbDatabaseName |
    .db.secretKey = $secretKey' \
   $RUNNER_DIR/dittoe-runner.json > $RUNNER_DIR/dittoe-runner.tmp && mv $RUNNER_DIR/dittoe-runner.tmp $RUNNER_DIR/dittoe-runner.json

chown ec2-user:ec2-user $RUNNER_DIR/dittoe-runner.json

# The runner working directory is mutable state and must be prepared by the
# provider bootstrap, not inferred from the JAR location at execution time.
RUNNER_WORKING_DIR=$(jq -r '.runnerWorkingDirectory // "/home/ec2-user/dittoe-engine"' $RUNNER_DIR/dittoe-runner.json)
install -d -m 0775 -o ec2-user -g ec2-user "$RUNNER_WORKING_DIR"

RELEASE_MANIFEST=/etc/everyarrow/dittoe-runner-release.json
test -f "$RELEASE_MANIFEST" || { _ts "fatal: immutable runner release manifest is missing"; exit 1; }
EXPECTED_RUNNER_SHA=$(jq -er '.artifactSha256' "$RELEASE_MANIFEST")
ACTUAL_RUNNER_SHA=$(sha256sum "$RUNNER_DIR/dittoe-runner.jar" | awk '{print $1}')
test "$ACTUAL_RUNNER_SHA" = "$EXPECTED_RUNNER_SHA" || {
   _ts "fatal: baked DITTOE runner checksum does not match its release manifest"
   exit 1
}

# Write environment for the DITTOE Runner systemd service.
cat > /etc/dittoe-runner.env << EOF
CONSOLE_SERVICE_HOST=${CONSOLE_SERVICE_HOST}
CONSOLE_SERVICE_LOG_PORT=${CONSOLE_SERVICE_LOG_PORT}
EOF
systemctl daemon-reload || true

_ts '=== boothook DONE ==='
touch /var/run/dittoe-boothook-done
[ -d "$EFS_MOUNT_POINT" ] && cp $BOOTHOOK_LOG $EFS_MOUNT_POINT/dittoe-boothook-$(hostname -s).log 2>/dev/null || true
