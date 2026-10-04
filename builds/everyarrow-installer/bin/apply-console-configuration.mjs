import fs from 'node:fs/promises';
import path from 'node:path';
import { pathToFileURL } from 'node:url';

// Explicit public delivery boundary. This is not a second source of setting definitions.
const publicKeys = new Set(['VITE_BACKEND_SERVICES_URI', 'VITE_CONSOLE_ID', 'VITE_CONSOLE_SLUG',
  'VITE_QUERY_PATH', 'VITE_EVENT_PATH', 'VITE_FOUNDRY_QUERY_PATH', 'VITE_FOUNDRY_EVENT_PATH',
  'VITE_SOCKET_URI', 'VITE_SOCKET_SERVER_PATH', 'VITE_ENABLE_DEBUG', 'VITE_EVENT_MANAGER_SURFACE']);

export function mergeConsoleConfiguration(source, snapshot, baseline) {
  if (!Number.isSafeInteger(snapshot?.revision) || snapshot.revision < 0 || !snapshot.values
      || typeof snapshot.values !== 'object' || Array.isArray(snapshot.values)) throw new Error('Invalid configuration export');
  const match = source.match(/^(?:\s*\/\/[^\n]*\n)*\s*window\.__RUNTIME_CONFIG__\s*=\s*(\{[\s\S]*\})\s*;?\s*$/);
  if (!match) throw new Error('Expected installer-generated config.js; refusing to evaluate JavaScript');
  const current = JSON.parse(match[1]);
  if (!current || Array.isArray(current)) throw new Error('Invalid existing configuration');
  for (const [key, value] of Object.entries(snapshot.values)) {
    if (!publicKeys.has(key) || (value !== null && (typeof value !== 'string' || value.length > 4096 || /[\0\r\n]/.test(value)))) {
      throw new Error('Export contains an unsupported public configuration value');
    }
    if (value === null) {
      if (!baseline) throw new Error('Reset requires the original public configuration baseline');
      if (Object.hasOwn(baseline, key)) current[key] = baseline[key];
      else delete current[key];
    } else current[key] = value;
  }
  return `// Managed Console configuration revision ${snapshot.revision}. Public values only.\nwindow.__RUNTIME_CONFIG__ = ${JSON.stringify(current, null, 2)};\n`;
}

async function main() {
  const [installation, exportFile] = process.argv.slice(2);
  if (!installation || !exportFile) throw new Error('Usage: node apply-console-configuration.mjs INSTALLATION EXPORT.json');
  const config = path.join(path.resolve(installation), 'docker', 'console', 'config.js');
  const source = await fs.readFile(config, 'utf8');
  const snapshot = JSON.parse(await fs.readFile(path.resolve(exportFile), 'utf8'));
  // Retain only the explicit public keys, never the full original file as a data snapshot.
  const baselinePath = `${config}.managed-baseline.json`;
  let baseline;
  try { baseline = JSON.parse(await fs.readFile(baselinePath, 'utf8')); }
  catch (error) {
    if (error.code !== 'ENOENT') throw error;
    const parsed = mergeConsoleConfiguration(source, { revision: snapshot.revision, values: {} });
    const original = JSON.parse(parsed.slice(parsed.indexOf('=') + 1).trim().replace(/;$/, ''));
    baseline = Object.fromEntries(Object.entries(original).filter(([key]) => publicKeys.has(key)));
    await fs.writeFile(baselinePath, JSON.stringify(baseline, null, 2), { flag: 'wx', mode: 0o600 });
  }
  const updated = mergeConsoleConfiguration(source, snapshot, baseline);
  // Exclusive backup prevents accidentally replacing the operator's rollback copy.
  await fs.writeFile(`${config}.before-revision-${snapshot.revision}`, source, { flag: 'wx', mode: 0o600 });
  await fs.writeFile(`${config}.pending`, updated, { mode: 0o600 });
  await fs.rename(`${config}.pending`, config);
  console.log('Updated Docker Console config.js. Recreate the console container and refresh browser clients to activate.');
}

if (process.argv[1] && import.meta.url === pathToFileURL(path.resolve(process.argv[1])).href) {
  main().catch(error => { console.error(error.message); process.exitCode = 1; });
}
