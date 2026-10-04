import { readFileSync } from 'node:fs';
import { describe, expect, it } from 'vitest';

describe('Console build validation gate', () => {
  const script = readFileSync(new URL('../scripts/build.js', import.meta.url), 'utf8');
  const manifest = JSON.parse(readFileSync(new URL('../package.json', import.meta.url), 'utf8'));

  it('routes both build modes through the checked build entry point', () => {
    expect(manifest.scripts.build).toBe('node scripts/build.js');
    expect(manifest.scripts['build:only']).toBe('node scripts/build.js --skip-config');
    expect(manifest.scripts.typecheck).toBe('tsc --noEmit -p tsconfig.json');
  });

  it('checks types before bundling, outside the optional config generation', () => {
    const check = script.indexOf("run(process.execPath, [typecheckBin, '--noEmit', '-p', 'tsconfig.json'], buildEnv);");
    const bundle = script.indexOf("run(process.execPath, [viteBin, 'build'], buildEnv);");
    const optionalConfig = script.indexOf("if (!process.argv.includes('--skip-config'))");
    expect(check).toBeGreaterThan(-1);
    expect(bundle).toBeGreaterThan(check);
    expect(optionalConfig).toBeGreaterThan(bundle);
    expect(script).toContain('process.exit(result.status ?? 1)');
  });
});
