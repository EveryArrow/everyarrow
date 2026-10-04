import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_SOURCE = path.resolve(TEST_DIR, "../bin/create-everyarrow.mjs");

test("uses the streamlined local platform defaults", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /projectName: "everyarrow-docker"/);
  assert.match(source, /mode: "local"/);
  assert.match(source, /enableMfa: false/);
  assert.match(source, /"disable-mfa"/);
  assert.match(source, /flags\.disableMfa\s+\?\s+false/);
  assert.match(source, /"fresh"/);
  assert.match(source, /"refresh-artifacts"/);
  assert.match(source, /\["down", "--volumes", "--remove-orphans"\]/);
  assert.match(source, /args\.push\("--build", "--force-recreate"\)/);
  assert.match(source, /refreshReleaseArtifacts\(targetDir\)/);
  assert.match(source, /refreshFreshInstallSeeds\(targetDir\)/);
  assert.match(source, /artemis-data:\/var\/lib\/artemis-instance[\s\S]*?restart: always/);
  assert.match(source, /EA_PLUGIN_ROOT:[\s\S]*?restart: always/);
  assert.match(source, /function consoleComposeService[\s\S]*?restart: always/);
  assert.match(source, /registration-state:\/var\/lib\/everyarrow-registration[\s\S]*?restart: always/);
  assert.doesNotMatch(source, /Infrastructure mode: cloud, local, or aws/);
  assert.doesNotMatch(source, /Product preset: platform, dittoe, perch, all/);
  assert.doesNotMatch(source, /Required MFA for default User/);
});

test("bounds Event Manager console logs independently of Runner logs", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");
  const eventManagerStart = source.indexOf("\n  event-manager:\n");
  const eventManagerEnd = source.indexOf("${dockerRunnerService(a)}", eventManagerStart);
  assert.ok(eventManagerStart >= 0 && eventManagerEnd > eventManagerStart);
  const eventManager = source.slice(eventManagerStart, eventManagerEnd);

  assert.match(eventManager, /logging:\s+driver: json-file\s+options:\s+max-size: "4g"\s+max-file: "5"/);
  assert.doesNotMatch(eventManager, /max-size: "10m"/);
});

test("initializes a writable DITTOE Runner work directory", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /mkdir -p \/workspace\/\.tmp\/dittoe-runner/);
  assert.match(source, /runnerWorkingDirectory: "\/workspace\/\.tmp\/dittoe-runner"/);
  assert.match(source, /pipelineExecutionDeadlineSeconds: 3600/);
  assert.match(source, /processForcedTerminationWaitSeconds: 15/);
  assert.match(source, /processStreamJoinWaitSeconds: 5/);
  assert.match(source, /stop_signal: SIGTERM/);
  assert.match(source, /stop_grace_period: \$\{runnerDeploymentShutdownAllowanceSeconds\(\)\}s/);
  assert.match(source, /const boundedProcessCleanup = Math\.max\(/);
  assert.match(source, /2 \* policy\.processStreamJoinWaitSeconds/);
  assert.match(source, /JAVA_TOOL_OPTIONS: "-XX:MaxRAMPercentage=20"/);
  assert.match(source, /DITTOE_ENGINE_HEAP_PERCENT: "50"/);
  assert.match(source, /test: \["CMD", "java", "-jar", "dittoe-runner\.jar", "--healthcheck"\]/);
  assert.match(source, /driver: json-file[\s\S]*?max-size: "10m"[\s\S]*?max-file: "5"/);
  assert.match(source, /diagnosticTailCharacters: 32768/);
  assert.match(source, /runnerArtifactRetentionDays: 7/);
  assert.match(source, /runnerArtifactRetentionCount: 20/);
});

test("selects the DITTOE runner provider and capacity explicitly", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.match(source, /answers\.dockerRunner = mode !== "cloud"/);
  assert.doesNotMatch(
    source,
    /answers\.dockerRunner = mode !== "cloud" && answers\.swarmRunnerProvider === "DOCKER"/,
  );
  assert.match(source, /SWARM_RUNNER_PROVIDER=\$\{a\.swarmRunnerProvider\}/);
  assert.match(source, /SWARM_DOCKER_RUNNER_ID=\$\{a\.dockerRunner \? a\.dockerRunnerId : ""\}/);
  assert.match(source, /SWARM_MAX_CONCURRENT_RUNNERS=\$\{a\.swarmMaxConcurrentRunners\}/);
  assert.match(source, /DITTOE_DOCKER_POOL_SIZE=\$\{a\.dockerRunnerPoolSize\}/);
  assert.match(source, /replicas: \\\$\{DITTOE_DOCKER_POOL_SIZE:-1\}/);
  assert.match(source, /cannot exceed --docker-runner-pool-size for DOCKER runners/);
});

test("seeds the PostgreSQL runtime discriminator", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");
  const matches = source.match(/'databaseType', 'PostgreSQLServer'/g) ?? [];

  assert.equal(matches.length, 2);
});

test("guarantees the default local Perch environment after canonical seeds", async () => {
  const source = await fs.readFile(INSTALLER_SOURCE, "utf8");

  assert.ok(source.includes("98-everyarrow-local-perch-environment.sql"));
  assert.match(source, /INSERT INTO perch\.environment \(id, name\)/);
  assert.match(source, /SELECT 1, 'local'/);
  assert.match(source, /UPDATE perch\.environment\s+SET name = 'local'\s+WHERE id = 1/);
});
