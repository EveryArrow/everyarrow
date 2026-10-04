import { test } from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { mergeConsoleConfiguration } from '../bin/apply-console-configuration.mjs';
import { POSTGRES_SEED_FILES } from '../lib/postgres-seed.mjs';

test('public configuration delivery preserves identity and rejects secret/unknown keys', () => {
  const source = 'window.__RUNTIME_CONFIG__ = {"VITE_KEYCLOAK_REALM":"existing","VITE_ENABLE_DEBUG":"true"};';
  const output = mergeConsoleConfiguration(source, { revision: 4, values: { VITE_ENABLE_DEBUG: 'false' } });
  assert.match(output, /"VITE_KEYCLOAK_REALM": "existing"/);
  assert.match(output, /"VITE_ENABLE_DEBUG": "false"/);
  assert.throws(() => mergeConsoleConfiguration(source, { revision: 5, values: { DB_PASSWORD: 'not-a-secret-fixture' } }));
  assert.throws(() => mergeConsoleConfiguration('executeSomething()', { revision: 5, values: {} }));
  const reset = mergeConsoleConfiguration(output, { revision: 6, values: { VITE_ENABLE_DEBUG: null } }, { VITE_ENABLE_DEBUG: 'true' });
  assert.match(reset, /"VITE_ENABLE_DEBUG": "true"/);
  assert.throws(() => mergeConsoleConfiguration(output, { revision: 6, values: { VITE_ENABLE_DEBUG: null } }));
});

test('one migration serves seed and upgrade; configuration remains metadata owned', () => {
  assert.ok(POSTGRES_SEED_FILES.includes('81_platform_configuration.sql'));
  const migration = fs.readFileSync(new URL('../seed-sql/81_platform_configuration.sql', import.meta.url), 'utf8');
  assert.match(migration, /CHECK\(NOT\(secret AND editable\)\)/);
  assert.match(migration, /configuration_audit/);
  assert.match(migration, /nav2\.platform\.deployment/);
  assert.match(migration, /component_key='admin-configuration'/);
});
