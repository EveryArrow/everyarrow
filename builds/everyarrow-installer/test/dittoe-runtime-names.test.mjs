import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO_ROOT = path.resolve(TEST_DIR, "..", "..", "..");

const runtimeOwners = [
  "builds/everyarrow-installer/bin/create-everyarrow.mjs",
  "plugins/dittoe-swarm-controller-plugin/src/main/resources/userdata.sh",
  "plugins/dittoe-swarm-controller-plugin/src/main/java/com/everyarrow/eventengine/plugins/swarm/domain/SwarmProvisioningWorkflow.java",
  "tools/Java/dittoe-runner/src/main/java/com/everyarrow/dittoe/swarm/runner/config/Config.java",
  "plugins/everyarrow-console-plugin/src/main/java/com/everyarrow/eventengine/plugins/console/domain/SetupOrchestration.java",
];

test("Docker runner streams logs to the internal Console receiver", async () => {
  const source = await fs.readFile(path.join(REPO_ROOT, runtimeOwners[0]), "utf8");
  assert.match(source, /consoleSocketAddress: "event-manager"/);
});

test("uses only DITTOE Runner names in active runtime owners", async () => {
  const sources = await Promise.all(
    runtimeOwners.map(async (relativePath) => ({
      relativePath,
      source: await fs.readFile(path.join(REPO_ROOT, relativePath), "utf8"),
    })),
  );

  for (const { relativePath, source } of sources) {
    assert.doesNotMatch(source, /tap[-_ ]runner/i, relativePath);
    assert.doesNotMatch(source, /tapControllerTempDirectory/, relativePath);
    assert.doesNotMatch(source, /tap-boothook/i, relativePath);
  }
});

test("keeps the canonical runner config, service, and instance names aligned", async () => {
  const [userdata, provisioning, config] = await Promise.all([
    fs.readFile(path.join(REPO_ROOT, runtimeOwners[1]), "utf8"),
    fs.readFile(path.join(REPO_ROOT, runtimeOwners[2]), "utf8"),
    fs.readFile(path.join(REPO_ROOT, runtimeOwners[3]), "utf8"),
  ]);

  assert.match(userdata, /\/home\/ec2-user\/dittoe-runner/);
  assert.match(userdata, /dittoe-runner\.json/);
  assert.match(userdata, /\/etc\/dittoe-runner\.env/);
  assert.match(userdata, /dittoe-boothook-done/);
  assert.match(provisioning, /dittoe-runner-/);
  assert.match(provisioning, /%DITTOE_SWARM_TEMP_DIRECTORY%/);
  assert.match(config, /@SerializedName\("dittoeSwarmTempDirectory"\)/);
});

test("creates orchestration telemetry under the canonical DITTOE identity", async () => {
  const source = await fs.readFile(
    path.join(REPO_ROOT, runtimeOwners.at(-1)),
    "utf8",
  );

  assert.match(source, /systemName = "EveryArrow"/);
  assert.match(source, /applicationName = "DITTOE Swarm"/);
  assert.doesNotMatch(source, /"EQB"|"TAP"|"TAP Controller"/);
});
