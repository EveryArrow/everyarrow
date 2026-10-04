/* global process */
import { spawnSync } from 'child_process';
import { createRequire } from 'module';
import { dirname, join } from 'path';

const require = createRequire(import.meta.url);
const typecheckBin = join(
  dirname(require.resolve('typescript/package.json')),
  'bin',
  'tsc'
);
const viteBin = join(
  dirname(require.resolve('vite/package.json')),
  'bin',
  'vite.js'
);

const buildEnv = {
  ...process.env,
  NODE_OPTIONS: '--max-old-space-size=4096',
};

delete buildEnv.VITE_BACKEND_LAMBDA_API_KEY;
delete buildEnv.VITE_BACKEND_LAMBDA_INSTANCE_ID;
delete buildEnv.VITE_BACKEND_LAMBDA_URI;

const run = (command, args, env = process.env) => {
  const result = spawnSync(command, args, {
    cwd: process.cwd(),
    env,
    stdio: 'inherit',
  });

  if (result.error) {
    console.error(result.error);
  }

  if (result.status !== 0) {
    process.exit(result.status ?? 1);
  }
};

// Vite transpiles TypeScript but does not validate its contracts.
// Both build modes must pass type checking before producing an artifact.
run(process.execPath, [typecheckBin, '--noEmit', '-p', 'tsconfig.json'], buildEnv);
run(process.execPath, [viteBin, 'build'], buildEnv);

if (!process.argv.includes('--skip-config')) {
  run(process.execPath, ['scripts/generate-config.js']);
}
