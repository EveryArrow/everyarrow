import { describe, expect, it } from 'vitest';
import { buildFoundryRequestUrl, readFoundryQueryParameters } from './foundryRequest';

describe('Foundry generated query parameters', () => {
  it('preserves explicit empty lists and complete composite JSON keys for the runtime contract', () => {
    const composite = JSON.stringify({ id: 7, part: 'x&y + / %' });
    for (const value of ['[]', composite, JSON.stringify([{ id: 7, part: 'x&y + / %' }])]) {
      const parameters = readFoundryQueryParameters([{ key: 'ids', value }]);
      const result = buildFoundryRequestUrl('https://example.test/items?ids=old', parameters);
      expect(new URL(result).searchParams.getAll('ids')).toEqual([value]);
    }
    expect(buildFoundryRequestUrl('/items?ids=old', [
      { key: 'ids', value: '[]', disabled: true },
    ])).toBe('/items');
  });

  it('replaces generated examples with repeated encoded values without double encoding', () => {
    const parameters = readFoundryQueryParameters([
      { key: 'ids', value: 'a/b & c', disabled: false },
      { key: 'ids', value: '100%+x', disabled: false },
      { key: 'name', value: 'ignored', disabled: true },
    ]);
    const result = buildFoundryRequestUrl(
      'https://example.test/items?ids=0&name=old&other=a%2Fb#response', parameters
    );
    const url = new URL(result);
    expect(url.searchParams.getAll('ids')).toEqual(['a/b & c', '100%+x']);
    expect(url.searchParams.has('name')).toBe(false);
    expect(url.searchParams.get('other')).toBe('a/b');
    expect(url.hash).toBe('#response');
    expect(result).toContain('ids=a%2Fb+%26+c&ids=100%25%2Bx');
  });

  it('distinguishes omitted parameters from enabled empty values and stringifies zero/false', () => {
    const parameters = readFoundryQueryParameters([
      { key: 'name', value: '', disabled: false },
      { key: 'id', value: 0 },
      { key: 'enabled', value: false },
      { key: 'omitted', value: null, disabled: true },
    ]);
    expect(buildFoundryRequestUrl('/items', parameters)).toBe('/items?name=&id=0&enabled=false');
    expect(buildFoundryRequestUrl('/items?name=old', [{ key: 'name', value: '', disabled: true }]))
      .toBe('/items');
  });

  it('leaves raw URLs unchanged when no generated query controls exist', () => {
    expect(buildFoundryRequestUrl('/items?name=a%20b', [])).toBe('/items?name=a%20b');
    expect(readFoundryQueryParameters(undefined)).toEqual([]);
    expect(readFoundryQueryParameters([null, 1, {}, { key: 1 }])).toEqual([]);
  });
});
