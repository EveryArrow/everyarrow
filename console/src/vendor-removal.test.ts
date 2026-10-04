import { readFileSync, readdirSync } from 'node:fs';
import { extname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const consoleRoot = fileURLToPath(new URL('..', import.meta.url));
const sourceRoot = join(consoleRoot, 'src');
const thisFile = fileURLToPath(import.meta.url);
const forbiddenTerms = ['dev' + 'extreme', 'dev' + 'express', 'dx' + '-'];

function sourceFiles(directory: string): string[] {
  return readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
    const path = join(directory, entry.name);
    if (entry.isDirectory()) return sourceFiles(path);
    return ['.css', '.html', '.js', '.json', '.ts', '.tsx'].includes(extname(path))
      ? [path]
      : [];
  });
}

describe('Console dependency removal', () => {
  it('contains no removed vendor source, style, or package references', () => {
    const files = [
      join(consoleRoot, 'index.html'),
      join(consoleRoot, 'package.json'),
      join(consoleRoot, 'package-lock.json'),
      ...sourceFiles(sourceRoot),
    ].filter((path) => path !== thisFile);

    const violations = files.flatMap((path) => {
      const content = readFileSync(path, 'utf8').toLowerCase();
      return forbiddenTerms
        .filter((term) => content.includes(term))
        .map((term) => `${path}: ${term}`);
    });

    expect(violations).toEqual([]);
  });
});
