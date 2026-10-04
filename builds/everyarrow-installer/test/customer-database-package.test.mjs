import assert from "node:assert/strict";
import { createHash } from "node:crypto";
import fs from "node:fs/promises";
import os from "node:os";
import path from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";

import {
  POSTGRES_SEED_FILES,
  POSTGRES_FINANCE_FILES,
  copyPostgresSeedSql,
  loadAdventureWorksManifest,
} from "../lib/postgres-seed.mjs";

const INSTALLER_ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), "..");
const PRODUCT_ROOT = path.resolve(INSTALLER_ROOT, "../..");
const SEED_ROOT = path.join(INSTALLER_ROOT, "seed-sql");
const hash = (bytes) => createHash("sha256").update(bytes).digest("hex");

test("fresh installs copy the exact canonical finance files after all product seeds", async (t) => {
  const targetDir = await fs.mkdtemp(path.join(os.tmpdir(), "ea-customer-db-"));
  t.after(() => fs.rm(targetDir, { recursive: true, force: true }));
  const copied = await copyPostgresSeedSql({ targetDir, sourceCandidates: [SEED_ROOT], logger: { log() {} } });
  assert.equal(copied.length, POSTGRES_SEED_FILES.length + POSTGRES_FINANCE_FILES.length);
  const manifest = JSON.parse(await fs.readFile(path.join(PRODUCT_ROOT,
    "scripts/database-upgrades/everyarrow-docker-manifest.json"), "utf8"));
  for (const [index, fileName] of POSTGRES_FINANCE_FILES.entries()) {
    const source = `database/finance/${fileName}`;
    assert.equal(manifest.migrations.filter((migration) => migration.source === source).length, 1);
    const original = await fs.readFile(path.join(PRODUCT_ROOT, source));
    const output = await fs.readFile(path.join(targetDir, "docker/initdb", copied[POSTGRES_SEED_FILES.length + index]));
    assert.equal(hash(output), hash(original));
  }
});

test("missing required product or finance inputs fail before creating initdb", async (t) => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), "ea-missing-db-"));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  const targetDir = path.join(root, "generated");
  await assert.rejects(copyPostgresSeedSql({ targetDir, sourceCandidates: [root] }), /Required EveryArrow seed SQL/);
  await assert.rejects(copyPostgresSeedSql({ targetDir, sourceCandidates: [SEED_ROOT], financeSourceDir: root }), /Required PostgreSQL seed input/);
  await assert.rejects(fs.stat(path.join(targetDir, "docker/initdb")), { code: "ENOENT" });
});

test("reviewed historical migrations retain their exact bytes and include dependencies", async () => {
  const manifest = JSON.parse(await fs.readFile(path.join(PRODUCT_ROOT,
    "scripts/database-upgrades/everyarrow-docker-manifest.json"), "utf8"));
  const provenance = JSON.parse(await fs.readFile(path.join(PRODUCT_ROOT,
    "database/migration-provenance.json"), "utf8"));
  assert.equal(new Set(manifest.migrations.map((entry) => entry.id)).size, manifest.migrations.length);
  assert.equal(new Set(manifest.migrations.map((entry) => path.basename(entry.source))).size, manifest.migrations.length);
  for (const record of provenance.retained) {
    const migration = manifest.migrations.find((entry) => entry.id === record.id);
    assert.ok(migration, `Historical migration missing: ${record.id}`);
    assert.equal(migration.source, record.source);
    assert.equal(migration.transactionMode, record.transactionMode);
    assert.equal(hash(await fs.readFile(path.join(PRODUCT_ROOT, record.source))), record.sha256);
  }
  let includes = 0;
  for (const migration of manifest.migrations) {
    const sql = await fs.readFile(path.join(PRODUCT_ROOT, migration.source), "utf8");
    for (const include of sql.matchAll(/^\\ir\s+(\S+)\s*$/gm)) {
      includes += 1;
      const includedSource = path.posix.join(path.posix.dirname(migration.source), include[1]);
      assert.ok(manifest.migrations.some((entry) => entry.source === includedSource));
    }
  }
  assert.equal(includes, 4);
  for (const excluded of provenance.excluded) {
    assert.ok(!manifest.migrations.some((entry) => entry.id === excluded.id));
    await assert.rejects(fs.stat(path.join(PRODUCT_ROOT, excluded.source)), { code: "ENOENT" });
  }
});

test("fresh bootstrap contains product registrations without obsolete internal objects", async () => {
  const ddl = await fs.readFile(path.join(SEED_ROOT, "00_everyarrow_ddl.sql"), "utf8");
  const data = await fs.readFile(path.join(SEED_ROOT, "20_everyarrow_data.sql"), "utf8");
  assert.doesNotMatch(ddl, /CREATE TABLE (?:event_manager\.registry_functions_backup|public\.codex_swarm_state_backup)/);
  assert.equal(/^INSERT INTO app_security\.(?:customer|principal|principal_credential|principal_identity)\s*\(/m.test(data), false,
    "Bootstrap must not insert customer identities or credentials");
  assert.doesNotMatch(data, /\(\s*'marketing'\s*,/);
  assert.match(data, /'EveryArrow Platform'/);
  assert.match(data, /INSERT INTO connector\.supported_servers/);
  assert.match(data, /INSERT INTO event_manager\.registry_tables/);
});

test("unavailable or malformed sample-data manifests fail with an explicit error", async (t) => {
  const root = await fs.mkdtemp(path.join(os.tmpdir(), "ea-demo-manifest-"));
  t.after(() => fs.rm(root, { recursive: true, force: true }));
  assert.throws(() => loadAdventureWorksManifest(root), /AdventureWorks release manifest is missing/);
  await fs.writeFile(path.join(root, "manifest.json"), JSON.stringify({ schemaVersion: 1 }));
  assert.throws(() => loadAdventureWorksManifest(root), /AdventureWorks release seed manifest is invalid/);
  await fs.writeFile(path.join(root, "manifest.json"), "null");
  assert.throws(() => loadAdventureWorksManifest(root), /AdventureWorks release seed manifest is invalid/);
});
