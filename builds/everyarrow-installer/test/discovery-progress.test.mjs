import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { POSTGRES_SEED_FILES } from '../lib/postgres-seed.mjs';

test('fresh install and upgrades apply discovery progress after wizard receipts', () => {
  const base = '80_dittoe_wizard_operations.sql';
  const progress = '82_dittoe_discovery_progress.sql';
  assert.ok(POSTGRES_SEED_FILES.indexOf(base) >= 0);
  assert.ok(POSTGRES_SEED_FILES.indexOf(progress) > POSTGRES_SEED_FILES.indexOf(base));
  const manifest = JSON.parse(readFileSync(new URL('../../../scripts/database-upgrades/everyarrow-docker-manifest.json', import.meta.url), 'utf8'));
  const entries = Object.values(manifest).find(value => Array.isArray(value) && value.some(entry => entry.source?.endsWith(base)));
  assert.ok(entries);
  assert.ok(entries.findIndex(entry => entry.source.endsWith(progress)) > entries.findIndex(entry => entry.source.endsWith(base)));
});
