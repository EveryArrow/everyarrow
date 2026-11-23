import { existsSync, readFileSync } from "node:fs";
import fs from "node:fs/promises";
import { createHash } from "node:crypto";
import path from "node:path";
import { fileURLToPath } from "node:url";

export const POSTGRES_SEED_FILES = [
  "00_everyarrow_ddl.sql",
  "10_everyarrow_functions.sql",
  "20_everyarrow_data.sql",
  "30_everyarrow_privileges.sql",
  "40_everyarrow_observability.sql",
  "50_perch_operations_diagnostics.sql",
  "60_perch_toolbar.sql",
  "61_perch_failures_toolbar.sql",
  "70_perch_operations_hierarchy.sql",
  "71_perch_operations_latest_run_order.sql",
  "72_perch_operations_server_query.sql",
  "73_perch_operations_search_and_messages.sql",
  "74_perch_operations_active_execution_paths.sql",
  "75_perch_console_internal_traffic.sql",
  "76_perch_execution_stats_issue_46.sql",
  "80_dittoe_wizard_operations.sql",
  "81_platform_configuration.sql",
  "82_dittoe_discovery_progress.sql",
  "83_project_context_toolbar.sql",
  "84_platform_configuration_access.sql",
  "85_secured_objects_navigation.sql",
  "86_impersonation_sessions.sql",
  "87_security_runtime_boundary.sql",
];

export const POSTGRES_FINANCE_FILES = [
  "credit-gating-finance-ledger.sql",
  "credit-gating-status-services.sql",
  "credit-gating-license-import.sql",
];

export const ADVENTUREWORKS_SEED_FILE = "adventureworks_postgresql.sql.gz";
export const ADVENTUREWORKS_MANIFEST_FILE = "manifest.json";
export const ADVENTUREWORKS_INITDB_SEED_FILE = "91-adventureworks_postgresql.sql.gz";
export const ADVENTUREWORKS_INITDB_MANIFEST_FILE = "91-adventureworks-manifest.json";
export const ADVENTUREWORKS_SUPPORT_FILES = [
  "README.md",
  "LICENSE-MICROSOFT.txt",
  "LICENSE-POSTGRES-CONVERSION.txt",
];

const MODULE_ROOT = path.dirname(fileURLToPath(import.meta.url));
const DEFAULT_FINANCE_SOURCE = path.resolve(MODULE_ROOT, "../../../database/finance");
const DEFAULT_ADVENTUREWORKS_SOURCE = path.resolve(
  MODULE_ROOT,
  "..",
  "seed-data",
  "adventureworks",
);

export function loadAdventureWorksManifest(sourceDir = DEFAULT_ADVENTUREWORKS_SOURCE) {
  const manifestPath = path.join(sourceDir, ADVENTUREWORKS_MANIFEST_FILE);
  if (!existsSync(manifestPath)) {
    throw new Error(`AdventureWorks release manifest is missing: ${manifestPath}. Complete the reviewed sample-data package before generating a local installation.`);
  }
  const manifest = JSON.parse(readFileSync(manifestPath, "utf8"));
  validateAdventureWorksManifest(manifest);
  return manifest;
}

function validateAdventureWorksManifest(manifest) {
  if (
    manifest == null
    || typeof manifest !== "object"
    || manifest.schemaVersion !== 1
    || manifest.dataset !== "AdventureWorks"
    || manifest.artifact?.file !== ADVENTUREWORKS_SEED_FILE
    || !/^[a-f0-9]{64}$/.test(manifest.artifact?.compressedSha256 || "")
    || !Number.isSafeInteger(manifest.expected?.tableCount)
    || manifest.expected.tableCount <= 0
    || !Number.isSafeInteger(manifest.expected?.rowCount)
    || manifest.expected.rowCount < 0
  ) {
    throw new Error("AdventureWorks release seed manifest is invalid.");
  }
}

async function sha256(filePath) {
  const contents = await fs.readFile(filePath);
  return createHash("sha256").update(contents).digest("hex");
}

export function findPostgresSeedSource(sourceCandidates) {
  return sourceCandidates
    .filter(Boolean)
    .find((candidate) => (
      POSTGRES_SEED_FILES.every((file) => existsSync(path.join(candidate, file)))
    )) ?? "";
}

export async function copyPostgresSeedSql({
  targetDir,
  sourceCandidates,
  financeSourceDir = DEFAULT_FINANCE_SOURCE,
  logger = console,
}) {
  const sourceDir = findPostgresSeedSource(sourceCandidates);
  if (!sourceDir) {
    throw new Error(
      "Required EveryArrow seed SQL files were not found. Complete the canonical installer seed-sql package before generating an installation.",
    );
  }

  const inputs = [
    ...POSTGRES_SEED_FILES.map((fileName) => ({ fileName, sourceDir })),
    ...POSTGRES_FINANCE_FILES.map((fileName) => ({ fileName, sourceDir: financeSourceDir })),
  ];
  // Validate the complete input list before writing any initialization scripts.
  for (const input of inputs) {
    const sourcePath = path.join(input.sourceDir, input.fileName);
    if (!existsSync(sourcePath) || !(await fs.stat(sourcePath)).isFile()) {
      throw new Error(`Required PostgreSQL seed input is missing or not a file: ${sourcePath}`);
    }
  }

  const initDirectory = path.join(targetDir, "docker", "initdb");
  await fs.mkdir(initDirectory, { recursive: true });

  const copiedFiles = [];
  for (const [index, { fileName, sourceDir: inputSourceDir }] of inputs.entries()) {
    const destinationName = `${String(index + 1).padStart(2, "0")}-${fileName}`;
    await fs.copyFile(
      path.join(inputSourceDir, fileName),
      path.join(initDirectory, destinationName),
    );
    copiedFiles.push(destinationName);
  }

  logger.log(
    `[installer] Copied ${inputs.length} seed SQL files from ${sourceDir} and ${financeSourceDir}`,
  );
  return copiedFiles;
}

export async function copyAdventureWorksSeed({
  targetDir,
  sourceDir = DEFAULT_ADVENTUREWORKS_SOURCE,
  logger = console,
}) {
  const seedPath = path.join(sourceDir, ADVENTUREWORKS_SEED_FILE);
  const manifestPath = path.join(sourceDir, ADVENTUREWORKS_MANIFEST_FILE);
  if (!existsSync(seedPath) || !existsSync(manifestPath)) {
    throw new Error(
      `AdventureWorks release seed is incomplete: ${sourceDir}`,
    );
  }

  const manifest = loadAdventureWorksManifest(sourceDir);

  const actualHash = await sha256(seedPath);
  if (actualHash !== manifest.artifact.compressedSha256) {
    throw new Error(
      `AdventureWorks release seed checksum mismatch: expected ${manifest.artifact.compressedSha256}, got ${actualHash}.`,
    );
  }

  for (const fileName of ADVENTUREWORKS_SUPPORT_FILES) {
    const supportPath = path.join(sourceDir, fileName);
    if (!existsSync(supportPath) || !(await fs.stat(supportPath)).isFile()) {
      throw new Error(`AdventureWorks provenance or license file is missing: ${supportPath}`);
    }
  }
  const supportDirectory = path.join(targetDir, "docker", "demo", "adventureworks");
  await fs.mkdir(supportDirectory, { recursive: true });
  for (const fileName of ADVENTUREWORKS_SUPPORT_FILES) {
    await fs.copyFile(path.join(sourceDir, fileName), path.join(supportDirectory, fileName));
  }
  const initDirectory = path.join(targetDir, "docker", "initdb");
  await fs.mkdir(initDirectory, { recursive: true });
  await fs.copyFile(
    seedPath,
    path.join(initDirectory, ADVENTUREWORKS_INITDB_SEED_FILE),
  );
  await fs.copyFile(
    manifestPath,
    path.join(initDirectory, ADVENTUREWORKS_INITDB_MANIFEST_FILE),
  );
  logger.log(
    `[installer] Copied verified AdventureWorks release seed from ${sourceDir}`,
  );
  return {
    seedFile: ADVENTUREWORKS_INITDB_SEED_FILE,
    manifestFile: ADVENTUREWORKS_INITDB_MANIFEST_FILE,
    compressedSha256: actualHash,
    expected: manifest.expected,
  };
}
