import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';

const componentsCss = readFileSync(
  fileURLToPath(new URL('./components.css', import.meta.url)),
  'utf8'
);

describe('shared checkbox styles', () => {
  it('hides only toggle-slider inputs instead of every checkbox', () => {
    expect(componentsCss).toContain(".toggle-slider input[type='checkbox']");
    expect(componentsCss).not.toMatch(/\ninput\[type='checkbox'\]\s*\{/);
  });
});
