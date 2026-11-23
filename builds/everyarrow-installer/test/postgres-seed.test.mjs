import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

import {
  ADVENTUREWORKS_INITDB_MANIFEST_FILE,
  ADVENTUREWORKS_INITDB_SEED_FILE,
  ADVENTUREWORKS_MANIFEST_FILE,
  ADVENTUREWORKS_SEED_FILE,
  ADVENTUREWORKS_SUPPORT_FILES,
  POSTGRES_SEED_FILES,
  POSTGRES_FINANCE_FILES,
  copyAdventureWorksSeed,
  copyPostgresSeedSql,
} from "../lib/postgres-seed.mjs";

const TEST_DIR = path.dirname(fileURLToPath(import.meta.url));
const INSTALLER_ROOT = path.resolve(TEST_DIR, "..");

test("copies the canonical PostgreSQL seed files into Docker init order", async (t) => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), "everyarrow-postgres-seed-"));
  t.after(() => fs.rm(root, { recursive: true, force: true }));

  const sourceDir = path.join(root, "source");
  const targetDir = path.join(root, "generated");
  const financeSourceDir = path.join(root, "finance");
  await fs.mkdir(sourceDir, { recursive: true });
  await fs.mkdir(financeSourceDir, { recursive: true });

  for (const fileName of POSTGRES_SEED_FILES) {
    await fs.writeFile(path.join(sourceDir, fileName), `-- ${fileName}\n`);
  }
  for (const fileName of POSTGRES_FINANCE_FILES) {
    await fs.writeFile(path.join(financeSourceDir, fileName), `-- ${fileName}\n`);
  }

  const copiedFiles = await copyPostgresSeedSql({
    targetDir,
    sourceCandidates: [path.join(root, "missing"), sourceDir],
    financeSourceDir,
    logger: { log() {}, warn() {} },
  });

  assert.deepEqual(copiedFiles, [
    "01-00_everyarrow_ddl.sql",
    "02-10_everyarrow_functions.sql",
    "03-20_everyarrow_data.sql",
    "04-30_everyarrow_privileges.sql",
    "05-40_everyarrow_observability.sql",
    "06-50_perch_operations_diagnostics.sql",
    "07-60_perch_toolbar.sql",
    "08-61_perch_failures_toolbar.sql",
    "09-70_perch_operations_hierarchy.sql",
    "10-71_perch_operations_latest_run_order.sql",
    "11-72_perch_operations_server_query.sql",
    "12-73_perch_operations_search_and_messages.sql",
    "13-74_perch_operations_active_execution_paths.sql",
    "14-75_perch_console_internal_traffic.sql",
    "15-76_perch_execution_stats_issue_46.sql",
    "16-80_dittoe_wizard_operations.sql",
    "17-81_platform_configuration.sql",
    "18-82_dittoe_discovery_progress.sql",
    "19-83_project_context_toolbar.sql",
    "20-84_platform_configuration_access.sql",
    "21-85_secured_objects_navigation.sql",
    "22-86_impersonation_sessions.sql",
    "23-87_security_runtime_boundary.sql",
    "24-credit-gating-finance-ledger.sql",
    "25-credit-gating-status-services.sql",
    "26-credit-gating-license-import.sql",
  ]);

  for (const [index, sourceFile] of POSTGRES_SEED_FILES.entries()) {
    const destinationFile = copiedFiles[index];
    assert.equal(
      await fs.readFile(path.join(targetDir, "docker", "initdb", destinationFile), "utf8"),
      `-- ${sourceFile}\n`,
    );
  }
});

test("packages the Perch database functions declared by the customer plugin", async () => {
  const functionSource = (await Promise.all(POSTGRES_SEED_FILES.map((file) =>
    fs.readFile(path.join(INSTALLER_ROOT, "seed-sql", file), "utf8")))).join("\n");
  const metadata = JSON.parse(await fs.readFile(path.resolve(INSTALLER_ROOT, "../..",
    "plugins/perch/src/main/resources/META-INF/everyarrow/perch/perch.json"), "utf8"));
  assert.ok(metadata.services.length > 0);
  const declarations = new Set();
  for (const match of functionSource.matchAll(/CREATE\s+(?:OR\s+REPLACE\s+)?FUNCTION\s+(\w+)\.(\w+)\s*\(([^)]*)\)/g)) {
    const argumentTypes = match[3].trim().split(",").map((argument) => argument.trim().split(/\s+/).at(-1));
    declarations.add(`${match[1]}.${match[2]}(${argumentTypes.join(",")})`);
  }
  for (const service of metadata.services) {
    const signature = `${service.schema}.${service.function}(${service.jsonType})`;
    assert.ok(declarations.has(signature), `Missing customer Perch function: ${signature}`);
  }
});

test("uses one canonical Operations taxonomy SQL file for fresh installs and upgrades", async () => {
  const observabilitySource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "40_everyarrow_observability.sql"),
    "utf8",
  );
  const upgradeManifest = JSON.parse(
    await fs.readFile(
      path.resolve(
        INSTALLER_ROOT,
        "..",
        "..",
        "scripts",
        "database-upgrades",
        "everyarrow-docker-manifest.json",
      ),
      "utf8",
    ),
  );

  assert.ok(POSTGRES_SEED_FILES.includes("40_everyarrow_observability.sql"));
  assert.ok(observabilitySource.includes("'data_pipeline'"));
  assert.ok(observabilitySource.includes("'web_service'"));
  assert.ok(observabilitySource.includes("THEN 'DITTOE Swarm'"));
  assert.ok(!observabilitySource.includes("system_name = 'EQB'"));
  assert.ok(upgradeManifest.migrations.some((migration) => (
    migration.id === "20260818_operations_workload_taxonomy_issue_73"
    && migration.source === "builds/everyarrow-installer/seed-sql/40_everyarrow_observability.sql"
  )));
});

test("seeds the Projects toolbar for fresh installs and existing Docker databases", async () => {
  const dataSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "20_everyarrow_data.sql"),
    "utf8",
  );
  const upgradePath = path.resolve(
    INSTALLER_ROOT,
    "..",
    "..",
    "scripts",
    "database-upgrades",
    "everyarrow-project-toolbar.sql",
  );
  const upgradeSource = await fs.readFile(upgradePath, "utf8");
  const upgradeManifest = JSON.parse(await fs.readFile(
    path.resolve(INSTALLER_ROOT, "..", "..", "scripts", "database-upgrades", "everyarrow-docker-manifest.json"),
    "utf8",
  ));

  for (const source of [dataSource, upgradeSource]) {
    assert.match(source, /'toolbar\.projects\.create'[\s\S]*'onProjectsCreate'/);
    assert.match(
      source,
      /'toolbar\.projects\.archive'[\s\S]*'onProjectsArchive'/,
    );
    assert.match(source, /zone_item_key = 'toolbar\.projects\.refresh'/);
  }
  assert.match(upgradeSource, /ON CONFLICT \(id\) DO UPDATE/);
  assert.ok(
    upgradeManifest.migrations.some(
      (migration) =>
        migration.id === "20260818_project_toolbar_issue_137"
        && migration.source
          === "scripts/database-upgrades/everyarrow-project-toolbar.sql",
    ),
  );
});

test("normalizes the persisted DITTOE runner provider for fresh and upgraded databases", async () => {
  const ddlSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "00_everyarrow_ddl.sql"),
    "utf8",
  );
  const migrationPath = path.resolve(
    INSTALLER_ROOT,
    "..",
    "..",
    "scripts",
    "database-upgrades",
    "20260828_dittoe_runner_provider_issue_85.sql",
  );
  const migrationSource = await fs.readFile(migrationPath, "utf8");
  const upgradeManifest = JSON.parse(await fs.readFile(
    path.resolve(INSTALLER_ROOT, "..", "..", "scripts", "database-upgrades", "everyarrow-docker-manifest.json"),
    "utf8",
  ));

  for (const source of [ddlSource, migrationSource]) {
    assert.match(source, /pipeline_metadata_status_instance_provider_check/);
    assert.match(source, /instance_provider IN \('DOCKER', 'EC2'\)/);
  }
  assert.match(migrationSource, /WHEN 'LOCAL' THEN 'DOCKER'/);
  assert.match(migrationSource, /WHEN 'AWS' THEN 'EC2'/);
  assert.ok(upgradeManifest.migrations.some(
    (migration) => migration.id === "20260828_dittoe_runner_provider_issue_85"
      && migration.source === "scripts/database-upgrades/20260828_dittoe_runner_provider_issue_85.sql",
  ));
});

test("uses one canonical Perch toolbar seed for fresh installs and upgrades", async () => {
  const toolbarSourcePath = path.join(
    INSTALLER_ROOT,
    "seed-sql",
    "60_perch_toolbar.sql",
  );
  const toolbarSource = await fs.readFile(toolbarSourcePath, "utf8");
  const upgradeManifest = JSON.parse(await fs.readFile(
    path.resolve(
      INSTALLER_ROOT,
      "..",
      "..",
      "scripts",
      "database-upgrades",
      "everyarrow-docker-manifest.json",
    ),
    "utf8",
  ));

  assert.ok(POSTGRES_SEED_FILES.includes("60_perch_toolbar.sql"));
  assert.match(toolbarSource, /'toolbar\.perch\.dashboard'/);
  assert.match(toolbarSource, /'toolbar\.perch\.operations'/);
  assert.match(toolbarSource, /'toolbar\.perch\.logs'/);
  assert.match(toolbarSource, /'perch-global-filters'/);
  assert.match(toolbarSource, /'perch-internal-traffic-toggle'/);
  assert.ok(
    upgradeManifest.migrations.some(
      (migration) =>
        migration.id === "20260820_perch_toolbar_issue_133"
        && migration.source
          === "builds/everyarrow-installer/seed-sql/60_perch_toolbar.sql",
    ),
  );
});

test("uses one canonical Perch Operations hierarchy migration for installs and upgrades", async () => {
  const hierarchyPath = path.join(
    INSTALLER_ROOT,
    "seed-sql",
    "70_perch_operations_hierarchy.sql",
  );
  const hierarchySource = await fs.readFile(hierarchyPath, "utf8");
  const lazyHierarchySource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "71_perch_operations_latest_run_order.sql"),
    "utf8",
  );
  const serverQuerySource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "72_perch_operations_server_query.sql"),
    "utf8",
  );
  const searchMessagesSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "73_perch_operations_search_and_messages.sql"),
    "utf8",
  );
  const activeExecutionSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "74_perch_operations_active_execution_paths.sql"),
    "utf8",
  );
  const internalTrafficSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "75_perch_console_internal_traffic.sql"),
    "utf8",
  );
  const upgradeManifest = JSON.parse(await fs.readFile(
    path.resolve(
      INSTALLER_ROOT,
      "..",
      "..",
      "scripts",
      "database-upgrades",
      "everyarrow-docker-manifest.json",
    ),
    "utf8",
  ));

  assert.ok(POSTGRES_SEED_FILES.includes("50_perch_operations_diagnostics.sql"));
  assert.ok(POSTGRES_SEED_FILES.includes("61_perch_failures_toolbar.sql"));
  assert.ok(POSTGRES_SEED_FILES.includes("70_perch_operations_hierarchy.sql"));
  assert.ok(POSTGRES_SEED_FILES.includes("71_perch_operations_latest_run_order.sql"));
  assert.ok(POSTGRES_SEED_FILES.includes("72_perch_operations_server_query.sql"));
  assert.ok(POSTGRES_SEED_FILES.includes("73_perch_operations_search_and_messages.sql"));
  assert.ok(POSTGRES_SEED_FILES.includes("74_perch_operations_active_execution_paths.sql"));
  assert.ok(POSTGRES_SEED_FILES.includes("75_perch_console_internal_traffic.sql"));
  assert.ok(POSTGRES_SEED_FILES.includes("76_perch_execution_stats_issue_46.sql"));
  assert.match(hierarchySource, /parent_id IS NOT DISTINCT FROM var_job_id/);
  assert.match(lazyHierarchySource, /get_operations_hierarchy/);
  assert.match(lazyHierarchySource, /'unit_type'/);
  assert.match(lazyHierarchySource, /'execution_id'/);
  assert.match(lazyHierarchySource, /'has_children'/);
  assert.match(lazyHierarchySource, /'pagination'/);
  assert.match(lazyHierarchySource, /NOT .* = ANY\(.*path\)/);
  assert.match(lazyHierarchySource, /latest_run_at DESC NULLS LAST/);
  assert.match(serverQuerySource, /v_sort_field NOT IN/);
  assert.match(serverQuerySource, /v_sort_direction NOT IN/);
  assert.match(searchMessagesSource, /v_search varchar := NULLIF\(trim\(params->>'search'\), ''\)/);
  assert.match(searchMessagesSource, /visible\.application_name ILIKE/);
  assert.match(searchMessagesSource, /WHEN 'g' THEN 'job group'/);
  assert.match(searchMessagesSource, /'messages', NULLIF\(custom_json_object->'messages'/);
  assert.match(serverQuerySource, /visible\.name ILIKE/);
  assert.match(serverQuerySource, /v_unit_type_filter IS NULL/);
  assert.match(serverQuerySource, /sort_ordinal/);
  assert.match(activeExecutionSource, /execution_paths/);
  assert.match(internalTrafficSource, /hide_internal_traffic/);
  assert.match(internalTrafficSource, /everyarrow-console/);
  assert.ok(upgradeManifest.migrations.some((migration) => (
    migration.id === "20260822_perch_operations_hierarchy_issue_76"
    && migration.source
      === "builds/everyarrow-installer/seed-sql/70_perch_operations_hierarchy.sql"
  )));
  assert.ok(upgradeManifest.migrations.some((migration) => (
    migration.id === "20260822_perch_operations_latest_run_order_issue_76"
    && migration.source
      === "builds/everyarrow-installer/seed-sql/71_perch_operations_latest_run_order.sql"
  )));
  assert.ok(upgradeManifest.migrations.some((migration) => (
    migration.id === "20260822_perch_operations_server_query_issue_76"
    && migration.source
      === "builds/everyarrow-installer/seed-sql/72_perch_operations_server_query.sql"
  )));
  assert.ok(upgradeManifest.migrations.some((migration) => (
    migration.id === "20260822_perch_operations_search_messages_issue_76"
    && migration.source
      === "builds/everyarrow-installer/seed-sql/73_perch_operations_search_and_messages.sql"
  )));
});

test("copies only a checksum-verified AdventureWorks release seed", async (t) => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), "everyarrow-adventureworks-seed-"));
  t.after(() => fs.rm(root, { recursive: true, force: true }));

  const sourceDir = path.join(root, "source");
  const targetDir = path.join(root, "generated");
  const contents = Buffer.from("deterministic compressed fixture");
  const compressedSha256 = createHash("sha256").update(contents).digest("hex");
  await fs.mkdir(sourceDir, { recursive: true });
  for (const fileName of ADVENTUREWORKS_SUPPORT_FILES) {
    await fs.writeFile(path.join(sourceDir, fileName), `fixture ${fileName}`);
  }
  await fs.writeFile(path.join(sourceDir, ADVENTUREWORKS_SEED_FILE), contents);
  await fs.writeFile(
    path.join(sourceDir, ADVENTUREWORKS_MANIFEST_FILE),
    `${JSON.stringify({
      schemaVersion: 1,
      dataset: "AdventureWorks",
      artifact: {
        file: ADVENTUREWORKS_SEED_FILE,
        compressedSha256,
      },
      expected: { tableCount: 68, rowCount: 759240 },
    })}\n`,
  );

  const copied = await copyAdventureWorksSeed({
    targetDir,
    sourceDir,
    logger: { log() {} },
  });
  assert.deepEqual(copied, {
    seedFile: ADVENTUREWORKS_INITDB_SEED_FILE,
    manifestFile: ADVENTUREWORKS_INITDB_MANIFEST_FILE,
    compressedSha256,
    expected: { tableCount: 68, rowCount: 759240 },
  });
  assert.deepEqual(
    await fs.readFile(path.join(targetDir, "docker", "initdb", copied.seedFile)),
    contents,
  );
  for (const fileName of ADVENTUREWORKS_SUPPORT_FILES) {
    assert.equal(
      await fs.readFile(path.join(targetDir, "docker", "demo", "adventureworks", fileName), "utf8"),
      `fixture ${fileName}`,
    );
  }

  const noticePath = path.join(sourceDir, "LICENSE-MICROSOFT.txt");
  await fs.unlink(noticePath);
  const rejectedTarget = path.join(root, "missing-notice");
  await assert.rejects(
    copyAdventureWorksSeed({ targetDir: rejectedTarget, sourceDir, logger: { log() {} } }),
    /provenance or license file is missing/,
  );
  await assert.rejects(fs.stat(rejectedTarget), /ENOENT/);
  await fs.writeFile(noticePath, "fixture LICENSE-MICROSOFT.txt");

  await fs.writeFile(path.join(sourceDir, ADVENTUREWORKS_SEED_FILE), "tampered");
  await assert.rejects(
    copyAdventureWorksSeed({ targetDir, sourceDir, logger: { log() {} } }),
    /checksum mismatch/,
  );
});

test("ships a complete AdventureWorks manifest whose table counts reconcile", async () => {
  const sourceDir = path.join(INSTALLER_ROOT, "seed-data", "adventureworks");
  const manifest = JSON.parse(
    await fs.readFile(path.join(sourceDir, ADVENTUREWORKS_MANIFEST_FILE), "utf8"),
  );
  const seed = await fs.readFile(path.join(sourceDir, ADVENTUREWORKS_SEED_FILE));
  const compressedSha256 = createHash("sha256").update(seed).digest("hex");

  assert.equal(compressedSha256, manifest.artifact.compressedSha256);
  assert.equal(seed.length, manifest.artifact.compressedBytes);
  assert.equal(manifest.tables.length, manifest.expected.tableCount);
  assert.equal(
    manifest.tables.reduce((total, table) => total + table.rowCount, 0),
    manifest.expected.rowCount,
  );
  assert.equal(new Set(manifest.tables.map((table) => `${table.schema}.${table.name}`)).size, 68);
});

test("mounts generated seed files into the PostgreSQL initialization directory", async () => {
  const installerSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"),
    "utf8",
  );

  assert.match(
    installerSource,
    /- \.\/docker\/initdb:\/docker-entrypoint-initdb\.d:ro/,
  );
});

test("replaces the legacy commerce fixture with the validated AdventureWorks source", async () => {
  const installerSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"),
    "utf8",
  );
  const localDemoSeed = installerSource.slice(
    installerSource.indexOf("function localDemoDatabasesScript"),
    installerSource.indexOf("function eventManagerEnv"),
  );

  assert.match(localDemoSeed, /ADVENTUREWORKS_INITDB_SEED_FILE/);
  assert.match(localDemoSeed, /gunzip -c/);
  assert.match(localDemoSeed, /AdventureWorks table-count validation failed/);
  assert.match(localDemoSeed, /AdventureWorks row-count validation failed/);
  assert.match(localDemoSeed, /AdventureWorks PostgreSQL Source/);
  assert.match(localDemoSeed, /AdventureWorks S3 Stage/);
  assert.match(localDemoSeed, /AdventureWorks BigQuery Target/);
  assert.match(
    installerSource,
    /LOCAL_DEMO_SOURCE_CONNECTION_ID = 900001;[\s\S]*LOCAL_DEMO_TARGET_CONNECTION_ID = 900002;[\s\S]*LOCAL_DEMO_S3_CONNECTION_ID = 900003;[\s\S]*LOCAL_DEMO_BIGQUERY_CONNECTION_ID = 900004;/,
  );
  assert.match(localDemoSeed, /humanresources, person, production, purchasing, sales/);
  assert.doesNotMatch(localDemoSeed, /CREATE TABLE IF NOT EXISTS public\.customers/);
  assert.doesNotMatch(localDemoSeed, /Local Commerce Demo/);
  assert.doesNotMatch(installerSource, /LOCAL_DEMO_MODEL_ID|LOCAL_DEMO_MODEL_VERSION_ID/);
});

test("fresh startup refreshes all installer-owned local database seeds before teardown", async () => {
  const installerSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"),
    "utf8",
  );
  const composeCommand = installerSource.slice(
    installerSource.indexOf("async function composeCommand"),
    installerSource.indexOf("function runDockerCompose"),
  );
  const freshSeedRefresh = installerSource.slice(
    installerSource.indexOf("async function refreshFreshInstallSeeds"),
    installerSource.indexOf("function runDockerCompose"),
  );

  assert.ok(
    composeCommand.indexOf("await refreshFreshInstallSeeds(targetDir)")
      < composeCommand.indexOf('["down", "--volumes", "--remove-orphans"]'),
  );
  assert.match(
    freshSeedRefresh,
    /sourceCandidates: \[path\.join\(PACKAGE_ROOT, "seed-sql"\)\]/,
  );
  assert.match(freshSeedRefresh, /POSTGRES_SEED_FILES\.length/);
  for (const generatedSeed of [
    "00-everyarrow-local-settings.sql",
    "90-everyarrow-local-demo-databases.sh",
    "98-everyarrow-local-perch-environment.sql",
    "99-everyarrow-local-api-key.sql",
  ]) {
    assert.ok(freshSeedRefresh.includes(generatedSeed));
  }
  assert.match(
    freshSeedRefresh,
    /refusing to remove database volumes/,
  );
  assert.match(freshSeedRefresh, /await copyAdventureWorksSeed\(\{ targetDir \}\)/);
  assert.match(
    freshSeedRefresh,
    /path: "00-everyarrow-local-settings\.sql",[\s\S]*?mode: 0o644/,
  );
  assert.match(
    freshSeedRefresh,
    /path: "99-everyarrow-local-api-key\.sql",[\s\S]*?mode: 0o644/,
  );
});

test("materializes runnable database server metadata and protected credentials", async () => {
  const ddlSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "00_everyarrow_ddl.sql"),
    "utf8",
  );
  const functionSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "10_everyarrow_functions.sql"),
    "utf8",
  );
  const dataSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "20_everyarrow_data.sql"),
    "utf8",
  );

  const getPipelineMetadata = functionSource.slice(
    functionSource.indexOf("CREATE FUNCTION pipeline.get_pipeline_metadata(params json)"),
    functionSource.indexOf("-- Name: get_pipeline_metadata_group(json)"),
  );
  assert.match(getPipelineMetadata, /lower\(sss\.type\) \|\| 'Type'/);
  assert.match(getPipelineMetadata, /regexp_replace\(sss\.name/);
  assert.match(getPipelineMetadata, /lower\(tss\.type\) \|\| 'Type'/);
  assert.match(getPipelineMetadata, /regexp_replace\(tss\.name/);

  assert.match(
    dataSource,
    /\(56, 22, 'host', 'Host', 'localhost', true, 1, true\)/,
  );
  assert.match(
    dataSource,
    /\(59, 22, 'user', 'User', 'postgres', true, 4, true\)/,
  );
  assert.match(
    dataSource,
    /\(75, 8, 'dataset', 'Dataset', NULL, false, 3, false\)/,
  );
  assert.match(
    dataSource,
    /\(76, 19, 's3Prefix', 'Object Prefix', NULL, false, 6, false\)/,
  );
  assert.match(
    dataSource,
    /\(77, 19, 's3SessionToken', 'Session Token', NULL, false, 3, true\)/,
  );
  assert.match(
    dataSource,
    /'everyarrow-platform-console', 'EveryArrow Platform Console', 'platform', '\/platform', '\/pipelines'/,
  );
  assert.doesNotMatch(
    dataSource,
    /'everyarrow-platform-console', 'EveryArrow Platform Console', 'platform', '\/platform', '\/dittoe\/dashboard'/,
  );

  for (const operation of ["create", "update", "delete"]) {
    assert.match(
      functionSource,
      new RegExp(
        `CREATE OR REPLACE FUNCTION connector\\.${operation}_customer_server\\(params json\\)`,
      ),
    );
  }
  assert.match(
    functionSource,
    /LOCK TABLE connector\.customer_server IN SHARE ROW EXCLUSIVE MODE/,
  );
  assert.match(
    functionSource,
    /AND customer_id = \(v_params->>'customer_id'\)::uuid/,
  );
  assert.match(
    functionSource,
    /'Connection is still used by a model or project and cannot be deleted'/,
  );
  assert.match(
    functionSource,
    /upper\(COALESCE\(v_current\.status, 'PENDING'\)\) = 'WAITING'\s+AND v_status = 'PENDING'/,
  );
  assert.match(
    functionSource,
    /current_depth AS \([\s\S]*status\.status NOT IN \([\s\S]*depth\.depth = \(SELECT current_depth\.depth FROM current_depth\)/,
  );
  assert.match(
    functionSource,
    /CREATE OR REPLACE FUNCTION pipeline\.delete_orchestration\(params json\)[\s\S]*DELETE FROM pipeline\.pipeline_metadata_status[\s\S]*DELETE FROM pipeline\.pipeline_metadata_dependency[\s\S]*DELETE FROM pipeline\.pipeline_metadata_group_mapping[\s\S]*DELETE FROM pipeline\.pipeline_metadata_group/,
  );
  assert.match(
    functionSource,
    /failure_code = CASE[\s\S]*WHEN v_status = 'SUCCESSFUL'[\s\S]*THEN NULL[\s\S]*failure_message = CASE[\s\S]*WHEN v_status = 'SUCCESSFUL'[\s\S]*THEN NULL/,
  );
  assert.match(
    functionSource,
    /CREATE OR REPLACE FUNCTION event_manager\.service_call_log_create\(p_request jsonb\)[\s\S]*SECURITY DEFINER[\s\S]*ON CONFLICT \(id\) DO NOTHING/,
  );
  assert.match(
    functionSource,
    /CREATE OR REPLACE FUNCTION event_manager\.service_call_log_update\(p_request jsonb\)[\s\S]*SECURITY DEFINER[\s\S]*'updated', v_updated_id IS NOT NULL/,
  );
  assert.match(
    functionSource,
    /procedure\.proargtypes\[0\][\s\S]*'json'::regtype[\s\S]*'jsonb'::regtype/,
  );
  assert.match(
    functionSource,
    /registry_function\.database_name = current_database\(\)/,
  );
  assert.match(functionSource, /'missing_function_count'/);
  assert.doesNotMatch(
    functionSource,
    /registry_function\.registry_entry_kind IN \('java_handler', 'annotation_metadata'\)/,
  );
  assert.match(
    ddlSource,
    /CREATE TABLE event_manager\.project_order_source/,
  );
  assert.match(
    ddlSource,
    /CREATE INDEX project_order_source_customer_created_idx/,
  );
});

test("seeds a customer-scoped installation owner without assigning platform root", async () => {
  const dataSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "20_everyarrow_data.sql"),
    "utf8",
  );
  const bootstrapSource = dataSource.slice(
    dataSource.indexOf("-- Installer-safe platform identities."),
  );

  assert.match(
    dataSource,
    /'INSTALLATION_OWNER', 'Installation Owner', 'Installation Owner', 'CUSTOMER'/,
  );
  assert.match(
    bootstrapSource,
    /WHERE template\.template_key = 'INSTALLATION_OWNER'/,
  );
  assert.match(
    bootstrapSource,
    /v_customer_id, 'CUSTOMER', now\(\), now\(\), true,\s+'bootstrap:installation_owner'/,
  );
  assert.match(
    bootstrapSource,
    /WHERE role_row\.id IN \(v_owner_role_id, v_service_role_id\)/,
  );
  assert.doesNotMatch(
    bootstrapSource,
    /WHERE template\.template_key = 'EVERYARROW_ADMIN'/,
  );
  assert.doesNotMatch(bootstrapSource, /bootstrap:first_admin/);
});

test("seeds a least-privilege Billing Manager and assigns the bootstrap owner", async () => {
  const functionSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "10_everyarrow_functions.sql"),
    "utf8",
  );
  const dataSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "20_everyarrow_data.sql"),
    "utf8",
  );
  const customerCreate = functionSource.slice(
    functionSource.indexOf("CREATE FUNCTION app_security.customer_create(payload json)"),
    functionSource.indexOf("-- Name: customer_delete(json)"),
  );
  const roleCreate = functionSource.slice(
    functionSource.indexOf("CREATE FUNCTION app_security.role_create(p_data json)"),
    functionSource.indexOf("-- Name: role_delete(json)"),
  );

  assert.match(
    dataSource,
    /'BILLING_MANAGER', 'Billing Manager', 'Billing Manager', 'CUSTOMER'/,
  );
  assert.match(dataSource, /'bootstrap:billing_manager'/);
  assert.match(
    dataSource,
    /'event_manager\.api\.execution_credit_status',[\s\S]*'event_manager\.api\.execution_usage_summary'/,
  );
  assert.match(customerCreate, /payload->>'signup_principal_id'/);
  assert.match(customerCreate, /AND is_human/);
  assert.match(customerCreate, /principal_type <> 'customer'/);
  assert.match(customerCreate, /pg_advisory_xact_lock/);
  assert.match(customerCreate, /'signup:billing_manager'/);
  assert.match(customerCreate, /'already_exists', true/);
  assert.match(
    functionSource,
    /CREATE TRIGGER app_security_billing_manager_assignment_limit_biu/,
  );
  assert.match(roleCreate, /AND ux_visible/);
  assert.match(roleCreate, /v_template\.default_role_name/);
  assert.match(
    roleCreate,
    /v_template\.system_managed AND NOT v_template\.mutable_in_ux/,
  );
  assert.match(roleCreate, /v_template\.assignable_in_ux/);
  assert.match(roleCreate, /v_template\.mutable_in_ux/);
  assert.match(
    roleCreate,
    /WHEN v_template\.system_managed AND NOT v_template\.mutable_in_ux THEN 'BUILT_IN'/,
  );
  assert.match(
    roleCreate,
    /WHEN v_template\.system_managed AND NOT v_template\.mutable_in_ux THEN v_template\.template_key/,
  );
  assert.match(roleCreate, /already has a Billing Manager role/);
});

test("normalizes the platform project root away from Foundry configuration", async () => {
  const ddlSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "00_everyarrow_ddl.sql"),
    "utf8",
  );
  const functionSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "10_everyarrow_functions.sql"),
    "utf8",
  );
  const dataSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "20_everyarrow_data.sql"),
    "utf8",
  );
  const projectTable = ddlSource.slice(
    ddlSource.indexOf("CREATE TABLE event_manager.project ("),
    ddlSource.indexOf("CREATE TABLE event_manager.foundry_project_profile ("),
  );
  const foundryProfile = ddlSource.slice(
    ddlSource.indexOf("CREATE TABLE event_manager.foundry_project_profile ("),
    ddlSource.indexOf("CREATE TABLE event_manager.project_order_source ("),
  );

  assert.match(projectTable, /description text/);
  assert.match(projectTable, /status text DEFAULT 'ACTIVE'/);
  assert.match(projectTable, /is_default boolean DEFAULT false NOT NULL/);
  assert.match(projectTable, /archived_at timestamp with time zone/);
  assert.doesNotMatch(
    projectTable,
    /customer_server_id|schema_name|selected_tables|table_functions|model_id/,
  );

  for (const foundryField of [
    "customer_server_id",
    "schema_name",
    "selected_tables",
    "table_functions",
    "generation_status",
    "generation_status_detail",
    "model_id",
  ]) {
    assert.match(foundryProfile, new RegExp(foundryField));
  }
  assert.match(ddlSource, /foundry_project_profile_project_id_fkey/);
  assert.match(ddlSource, /project_customer_id_fkey/);

  assert.match(
    functionSource,
    /CREATE FUNCTION event_manager\.project_select_by_customer_id\(p_data json\)/,
  );
  assert.match(functionSource, /CREATE FUNCTION event_manager\.project_archive/);
  assert.match(
    functionSource,
    /CREATE FUNCTION event_manager\.project_resolve_default/,
  );
  assert.match(functionSource, /project_protect_default_trigger/);
  assert.match(functionSource, /The default project cannot be archived/);
  assert.match(
    dataSource,
    /SELECT event_manager\.project_resolve_default\([\s\S]*json_build_object\('customer_id', customer\.id\)[\s\S]*FROM app_security\.customer AS customer/,
  );
  assert.match(
    functionSource,
    /SELECT event_manager\.project_archive\(p_data\)/,
  );
  assert.doesNotMatch(
    functionSource.slice(
      functionSource.indexOf("CREATE FUNCTION event_manager.project_delete"),
      functionSource.indexOf("-- Name: project_endpoint_delete"),
    ),
    /DELETE FROM project/,
  );
});

test("models project connections as secret-safe associations", async () => {
  const ddlSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "00_everyarrow_ddl.sql"),
    "utf8",
  );
  const functionSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "10_everyarrow_functions.sql"),
    "utf8",
  );
  const associationTable = ddlSource.slice(
    ddlSource.indexOf("CREATE TABLE event_manager.project_connection ("),
    ddlSource.indexOf("CREATE TABLE event_manager.project_order_source ("),
  );
  const listFunction = functionSource.slice(
    functionSource.indexOf("CREATE FUNCTION event_manager.project_connection_select_by_project_id"),
    functionSource.indexOf("CREATE FUNCTION event_manager.project_connection_associate"),
  );
  const dissociateFunction = functionSource.slice(
    functionSource.indexOf("CREATE FUNCTION event_manager.project_connection_dissociate"),
    functionSource.indexOf("CREATE FUNCTION event_manager.project_connection_copy"),
  );
  const copyFunction = functionSource.slice(
    functionSource.indexOf("CREATE FUNCTION event_manager.project_connection_copy"),
    functionSource.indexOf("-- Name: record_source_inventory_table"),
  );
  const copyException = copyFunction.indexOf("EXCEPTION");
  const copyResponse = copyFunction.slice(
    copyFunction.lastIndexOf("RETURN json_build_object(", copyException),
    copyException,
  );

  assert.match(associationTable, /project_id uuid NOT NULL/);
  assert.match(associationTable, /customer_server_id integer NOT NULL/);
  assert.match(associationTable, /provenance text DEFAULT 'REUSED'/);
  assert.match(ddlSource, /project_connection_active_unique_idx/);
  assert.match(ddlSource, /project_connection_customer_server_id_fkey/);
  assert.doesNotMatch(listFunction, /connection_properties|connection_details/);
  assert.doesNotMatch(dissociateFunction, /DELETE FROM connector\.customer_server/);
  assert.match(copyFunction, /protected_values_encrypted/);
  assert.match(copyFunction, /replacement_properties/);
  assert.doesNotMatch(copyResponse, /connection_properties|replacement_properties/);
});

test("makes DITTOE orchestration and pipeline ownership project-scoped", async () => {
  const ddlSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "00_everyarrow_ddl.sql"),
    "utf8",
  );
  const functionSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "10_everyarrow_functions.sql"),
    "utf8",
  );
  const pipelineTable = ddlSource.slice(
    ddlSource.indexOf("CREATE TABLE pipeline.pipeline_metadata ("),
    ddlSource.indexOf("CREATE TABLE pipeline.pipeline_metadata_dependency ("),
  );
  const groupTable = ddlSource.slice(
    ddlSource.indexOf("CREATE TABLE pipeline.pipeline_metadata_group ("),
    ddlSource.indexOf("CREATE TABLE pipeline.pipeline_metadata_group_mapping ("),
  );
  const mappingTable = ddlSource.slice(
    ddlSource.indexOf("CREATE TABLE pipeline.pipeline_metadata_group_mapping ("),
    ddlSource.indexOf("CREATE TABLE pipeline.pipeline_metadata_group_notifications ("),
  );
  const finalBindings = functionSource.slice(
    functionSource.lastIndexOf("-- Final public bindings for issue #42"),
  );

  for (const table of [pipelineTable, groupTable, mappingTable]) {
    assert.match(table, /project_id uuid NOT NULL/);
  }
  assert.match(ddlSource, /pipeline_metadata_project_customer_fkey/);
  assert.match(ddlSource, /pipeline_metadata_group_project_customer_fkey/);
  assert.match(ddlSource, /pipeline_metadata_group_mapping_group_project_fkey/);
  assert.match(ddlSource, /pipeline_metadata_group_mapping_metadata_project_fkey/);
  assert.match(finalBindings, /get_pipeline_metadata_project_scoped/);
  assert.match(finalBindings, /project_id = NULLIF\(p_data->>'project_id'/);
  assert.match(finalBindings, /project_id = NULLIF\(params->>'project_id'/);
});

test("backfills legacy DITTOE ownership deterministically", async () => {
  const migrationSource = await fs.readFile(
    path.resolve(
      INSTALLER_ROOT,
      "..",
      "..",
      "scripts",
      "manual",
      "20260804_dittoe_project_ownership_issue_42.sql",
    ),
    "utf8",
  );

  assert.match(
    migrationSource,
    /md5\(customer_id::text \|\| ':everyarrow:legacy-dittoe'\)::uuid/,
  );
  assert.match(migrationSource, /'Legacy DITTOE'/);
  assert.match(migrationSource, /Existing orchestration mapping crosses customer ownership/);
  assert.match(migrationSource, /ALTER COLUMN project_id SET NOT NULL/);
});

test("versions Foundry artifacts immutably and keeps list responses body-free", async () => {
  const ddlSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "00_everyarrow_ddl.sql"),
    "utf8",
  );
  const functionSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "10_everyarrow_functions.sql"),
    "utf8",
  );
  const migrationSource = await fs.readFile(
    path.resolve(
      INSTALLER_ROOT,
      "..",
      "..",
      "scripts",
      "manual",
      "20260804_foundry_immutable_artifacts_issue_43.sql",
    ),
    "utf8",
  );
  const queryHandlerSource = await fs.readFile(
    path.resolve(
      INSTALLER_ROOT,
      "..",
      "..",
      "plugins",
      "foundry-plugin",
      "src",
      "main",
      "java",
      "com",
      "everyarrow",
      "eventengine",
      "plugins",
      "foundry",
      "processors",
      "FoundryQueryHandler.java",
    ),
    "utf8",
  );
  const artifactTable = ddlSource.slice(
    ddlSource.indexOf("CREATE TABLE event_manager.project_artifact ("),
    ddlSource.indexOf("CREATE TABLE event_manager.project_endpoint ("),
  );
  const artifactList = queryHandlerSource.slice(
    queryHandlerSource.indexOf("private String getProjectArtifacts"),
    queryHandlerSource.indexOf("private JsonObject getProjectArtifactVersion"),
  );

  assert.match(artifactTable, /project_id uuid NOT NULL/);
  assert.match(artifactTable, /version_number integer NOT NULL/);
  assert.match(artifactTable, /content_sha256 text NOT NULL/);
  assert.match(artifactTable, /storage_reference text/);
  assert.match(ddlSource, /project_endpoint_project_id_fkey/);
  assert.match(ddlSource, /project_artifact_project_id_fkey/);
  assert.match(ddlSource, /event_manager_project_artifact_version_idx/);
  assert.match(ddlSource, /event_manager_project_artifact_content_idx/);
  assert.match(functionSource, /CREATE OR REPLACE FUNCTION event_manager\.project_artifact_store/);
  assert.match(functionSource, /sha256\(convert_to/);
  assert.match(functionSource, /FOR UPDATE/);
  assert.match(functionSource, /Foundry artifact versions are immutable/);
  assert.match(migrationSource, /version_number = COALESCE\(version_number, 1\)/);
  assert.match(migrationSource, /DROP INDEX IF EXISTS event_manager\.event_manager_project_artifact_type_idx/);
  assert.doesNotMatch(artifactList, /'content', artifact\.content/);
  assert.match(artifactList, /content_size_bytes/);
});

test("correlates Perch execution history to authoritative projects", async () => {
  const ddlSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "00_everyarrow_ddl.sql"),
    "utf8",
  );
  const functionSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "10_everyarrow_functions.sql"),
    "utf8",
  );
  const migrationSource = await fs.readFile(
    path.resolve(
      INSTALLER_ROOT,
      "..",
      "..",
      "scripts",
      "manual",
      "20260804_perch_project_correlation_issue_44.sql",
    ),
    "utf8",
  );
  const executionStatsMigrationSource = await fs.readFile(
    path.resolve(
      INSTALLER_ROOT,
      "seed-sql",
      "76_perch_execution_stats_issue_46.sql",
    ),
    "utf8",
  );
  const hookSource = await fs.readFile(
    path.resolve(
      INSTALLER_ROOT,
      "..",
      "..",
      "plugins",
      "perch",
      "src",
      "main",
      "java",
      "com",
      "everyarrow",
      "eventengine",
      "internal",
      "plugins",
      "perch",
      "PerchHook.java",
    ),
    "utf8",
  );

  assert.match(ddlSource, /CREATE TABLE perch\.instrument_execution[\s\S]*?project_id uuid/);
  assert.match(ddlSource, /CREATE TABLE perch\.delete_instrument_execution[\s\S]*?project_id uuid/);
  assert.match(ddlSource, /instrument_execution_project_customer_fkey/);
  assert.match(ddlSource, /instrument_execution_project_start_idx/);
  assert.match(ddlSource, /instrument_unit_pk PRIMARY KEY \(id\)/);
  assert.match(functionSource, /enforce_instrument_execution_project_scope/);
  assert.match(functionSource, /Perch child execution project must match its parent/);
  assert.match(functionSource, /CREATE OR REPLACE FUNCTION perch\.get_project_runs/);
  assert.match(functionSource, /CREATE OR REPLACE FUNCTION perch\.get_project_logs/);
  assert.match(functionSource, /CREATE OR REPLACE FUNCTION perch\.get_project_metrics/);
  assert.match(executionStatsMigrationSource, /instrument_unit_pk PRIMARY KEY \(id\)/);
  assert.match(executionStatsMigrationSource, /execution\.customer_id =/);
  for (const functionName of [
    "get_job_executions_count",
    "get_jobs_success_rate",
    "get_jobs_with_most_errors",
    "get_latest_job_executions",
  ]) {
    assert.match(executionStatsMigrationSource, new RegExp(`perch\\.${functionName}\\(json\\)`));
  }
  assert.match(migrationSource, /pipeline\.pipeline_metadata_group/);
  assert.doesNotMatch(migrationSource, /application_name|system_name|unit_row\.name/);
  assert.match(hookSource, /PROJECT_ID_METADATA = "project\.id"/);
  assert.match(hookSource, /addIfNotBlank\(params, "project_id", context\.projectId\)/);
});

test("scopes Security assignments to referential projects without project-owned keys", async () => {
  const ddlSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "00_everyarrow_ddl.sql"),
    "utf8",
  );
  const functionSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "10_everyarrow_functions.sql"),
    "utf8",
  );
  const migrationSource = await fs.readFile(
    path.resolve(
      INSTALLER_ROOT,
      "..",
      "..",
      "scripts",
      "manual",
      "20260804_project_security_assignments_issue_45.sql",
    ),
    "utf8",
  );
  const projection = functionSource.slice(
    functionSource.lastIndexOf("CREATE OR REPLACE FUNCTION app_security.project_security_projection"),
    functionSource.lastIndexOf("CREATE OR REPLACE FUNCTION app_security.principal_role_assignment_select_by_principal"),
  );

  assert.match(ddlSource, /CREATE TABLE app_security\.principal_role_assignment[\s\S]*?project_id uuid/);
  assert.match(ddlSource, /app_security_assignment_project_customer_fk/);
  assert.match(ddlSource, /app_security_project_role_assignment_active_unique_idx/);
  assert.match(functionSource, /CREATE OR REPLACE FUNCTION app_security\.project_role_assignment_create/);
  assert.match(functionSource, /CREATE OR REPLACE FUNCTION app_security\.project_role_assignment_revoke/);
  assert.match(functionSource, /CREATE OR REPLACE FUNCTION app_security\.project_security_projection/);
  assert.match(functionSource, /project_row\.status = 'ACTIVE'/);
  assert.match(migrationSource, /ADD COLUMN IF NOT EXISTS project_id uuid/);
  assert.doesNotMatch(projection, /key_hash|credential_subject/);
  assert.match(projection, /key_prefix/);
  assert.doesNotMatch(`${ddlSource}\n${functionSource}`, /project_(?:api_)?key/i);
});

test("keeps internal release tooling out of the external installer and seed data", async () => {
  const installerSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "bin", "create-everyarrow.mjs"),
    "utf8",
  );
  const pluginReleaseBlock = installerSource.slice(
    installerSource.indexOf("const PLUGIN_RELEASES"),
    installerSource.indexOf("const DEFAULTS"),
  );
  const seedDirectory = path.join(INSTALLER_ROOT, "seed-sql");
  const seedFiles = await fs.readdir(seedDirectory);
  const seedContents = (
    await Promise.all(
      seedFiles
        .filter((fileName) => fileName.endsWith(".sql"))
        .map((fileName) => fs.readFile(path.join(seedDirectory, fileName), "utf8")),
    )
  ).join("\n");

  for (const forbiddenIdentifier of [
    "ea-operations-plugin",
    "ea_operations.bugstomper",
    "ea_operations.promotion",
    "bugstomper",
    "promotion-gate",
  ]) {
    assert.doesNotMatch(pluginReleaseBlock, new RegExp(forbiddenIdentifier, "i"));
    assert.doesNotMatch(seedContents, new RegExp(forbiddenIdentifier, "i"));
  }
});

test("seeds only EveryArrow-backed Console data-grid templates", async () => {
  const dataSource = await fs.readFile(
    path.join(INSTALLER_ROOT, "seed-sql", "20_everyarrow_data.sql"),
    "utf8",
  );

  assert.doesNotMatch(dataSource, /devextreme/i);
  assert.doesNotMatch(dataSource, /CustomStore/);
  assert.match(dataSource, /ServiceDataStoreGrid/);
  assert.match(dataSource, /ServiceDataStoreDefinition/);
});


test("terminates reflected function bodies before the next packaged function", async () => {
  const sql = await fs.readFile(path.join(INSTALLER_ROOT, "seed-sql", "10_everyarrow_functions.sql"), "utf8");
  assert.doesNotMatch(sql, /^\$function\$[ \t]*\r?$/m,
    "Reflected pg_get_functiondef bodies require a statement terminator when assembled into the seed");
});
