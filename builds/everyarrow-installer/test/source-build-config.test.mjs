import assert from 'node:assert/strict';
import fs from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import test from 'node:test';

test('local source configuration needs no published release or staged artifacts', async (t) => {
  const temporary = await fs.mkdtemp(path.join(os.tmpdir(), 'ea-source-config-'));
  t.after(() => fs.rm(temporary, { recursive: true, force: true }));
  const destination = path.join(temporary, 'installation');
  const installer = fileURLToPath(new URL('../bin/create-everyarrow.mjs', import.meta.url));
  const result = spawnSync(process.execPath, [installer, 'init', destination, '--yes', '--configuration-only'], {
    encoding: 'utf8', timeout: 30000,
  });
  assert.equal(result.status, 0, result.stderr);
  assert.doesNotMatch(result.stdout, /Resolving latest|Selected .* release/);
  for (const name of ['.env', 'docker-compose.yml', 'docker/config/ea.env']) {
    assert.ok((await fs.stat(path.join(destination, name))).isFile());
  }
  await assert.rejects(fs.stat(path.join(destination, 'docker/artifact-manifest.json')), { code: 'ENOENT' });
  assert.match(result.stdout, /artifacts must be built before startup/);
});
