import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { POSTGRES_SEED_FILES } from '../lib/postgres-seed.mjs';

test('project context and scoped configuration access are registered for install and upgrade', () => {
  const manifest = JSON.parse(readFileSync(new URL('../../../scripts/database-upgrades/everyarrow-docker-manifest.json', import.meta.url), 'utf8'));
  for (const file of ['83_project_context_toolbar.sql', '84_platform_configuration_access.sql']) {
    assert.ok(POSTGRES_SEED_FILES.includes(file));
    assert.ok(JSON.stringify(manifest).includes(`seed-sql/${file}`));
  }
});

test('installation configuration policy does not redefine root access or assign roles', () => {
  const sql = readFileSync(new URL('../seed-sql/84_platform_configuration_access.sql', import.meta.url), 'utf8');
  assert.doesNotMatch(sql, /CREATE (?:OR REPLACE )?(?:VIEW|FUNCTION) app_security\.(?:active_everyarrow_admin_assignment|check_everyarrow_admin_access)/i);
  assert.doesNotMatch(sql, /INSERT INTO app_security\.(?:role|principal_role_assignment)/i);
  assert.match(sql, /REVOKE ALL .* FROM PUBLIC/);
  assert.match(sql, /GRANT EXECUTE .* TO ea_runtime/);
});
