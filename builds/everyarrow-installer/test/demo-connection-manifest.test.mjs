import assert from "node:assert/strict";
import fs from "node:fs/promises";
import path from "node:path";
import { fileURLToPath } from "node:url";
import test from "node:test";

const TEST_ROOT = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_ROOT = path.resolve(TEST_ROOT, "..");

test("packages one credential-free AdventureWorks connection manifest", async () => {
  const manifestPath = path.join(
    INSTALLER_ROOT,
    "demo",
    "adventureworks-connections.json",
  );
  const manifestText = await fs.readFile(manifestPath, "utf8");
  const manifest = JSON.parse(manifestText);

  assert.equal(manifest.schemaVersion, 1);
  assert.deepEqual(
    manifest.connections.map(({ name, serverType }) => ({ name, serverType })),
    [
      { name: "AdventureWorks PostgreSQL Source", serverType: "PostgreSQL" },
      { name: "AdventureWorks S3 Stage", serverType: "S3" },
      { name: "AdventureWorks BigQuery Target", serverType: "BigQuery" },
    ],
  );
  assert.deepEqual(
    manifest.connections[1].connectionDetails.bucket,
    { $env: "EA_CONNECTION_DEMO_S3_BUCKET" },
  );
  assert.deepEqual(
    manifest.connections[1].connectionDetails.s3SessionToken,
    { $env: "EA_CONNECTION_AWS_SESSION_TOKEN" },
  );
  assert.deepEqual(
    manifest.connections[2].connectionDetails.key,
    { $env: "EA_CONNECTION_BIGQUERY_SERVICE_ACCOUNT_KEY" },
  );
  assert.doesNotMatch(
    manifestText,
    /AKIA[0-9A-Z]{16}|private_key|BEGIN PRIVATE KEY/,
  );
});

test("injects demo values at runtime without a KMS dependency", async () => {
  const installer = await fs.readFile(
    path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"),
    "utf8",
  );

  assert.match(
    installer,
    /path: "demo\/adventureworks-connections\.json",[\s\S]*content: ADVENTUREWORKS_CONNECTION_MANIFEST/,
  );
  for (const name of [
    "EA_CONNECTION_AWS_ACCESS_KEY_ID",
    "EA_CONNECTION_AWS_SECRET_ACCESS_KEY",
    "EA_CONNECTION_AWS_SESSION_TOKEN",
    "EA_CONNECTION_AWS_REGION",
    "EA_CONNECTION_DEMO_S3_BUCKET",
    "EA_CONNECTION_DEMO_S3_PREFIX",
    "EA_CONNECTION_BIGQUERY_SERVICE_ACCOUNT_KEY",
    "EA_CONNECTION_BIGQUERY_PROJECT",
    "EA_CONNECTION_BIGQUERY_DATASET",
  ]) {
    assert.match(installer, new RegExp(`${name}: \\\\?\\$\\{${name}:-\\}`));
  }
  assert.match(installer, /KMS is not required/);
  assert.doesNotMatch(installer, /EA_CONNECTION_KMS|AWS_KMS_KEY/);
});

test("does not package private cloud operator scripts or EA account bindings", async () => {
  const manifest = JSON.parse(await fs.readFile(path.resolve(INSTALLER_ROOT, "../..",
    "scripts/database-upgrades/everyarrow-docker-manifest.json"), "utf8"));
  assert.ok(!manifest.migrations.some(({ id }) => id === "20260816_seed_adventureworks_cloud_connections_issue_69"));
  const installer = await fs.readFile(path.join(INSTALLER_ROOT, "bin/create-everyarrow.mjs"), "utf8");
  assert.doesNotMatch(installer, /Open-EveryArrowDemoCloudSession|Sync-EveryArrowDemoConnections/);
});
