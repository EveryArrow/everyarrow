import { describe, expect, it, vi } from 'vitest';
vi.mock('../hooks/useBackend', () => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));
import { parseZoneAccess, loadZoneCreationOptions } from './zoneItemAccess';
import { sendQuery } from '../hooks/useBackend';
const id = '00000000-0000-4000-8000-000000000001';
const consoleId = '00000000-0000-4000-8000-000000000002';
const value = {
  id,
  consoleId,
  revision: 'a'.repeat(32),
  name: 'Item',
  description: null,
  icon: null,
  order: 0,
  protected: null,
  requirements: [],
  catalog: [],
};
describe('Console Zone Item editor response boundary', () => {
  it('rejects creation options with another console or mismatched zone membership', async () => {
    const options = {
      consoleId,
      catalog: [],
      zones: [{ id, name: 'Navigation', kind: 'NAV_LEVEL_1' }],
      items: [],
    };
    vi.mocked(sendQuery).mockResolvedValue({ ...options, consoleId: id });
    await expect(
      loadZoneCreationOptions(consoleId, new AbortController())
    ).rejects.toThrow();
    vi.mocked(sendQuery).mockResolvedValue({
      ...options,
      items: [{ id, name: 'Item', zoneId: consoleId, zoneKind: 'NAV_LEVEL_1' }],
    });
    await expect(
      loadZoneCreationOptions(consoleId, new AbortController())
    ).rejects.toThrow();
  });
  it('normalizes nullable members omitted by the HTTP serializer', () => {
    const wire = JSON.parse(
      JSON.stringify(value, (_key, v) => (v === null ? undefined : v))
    );
    expect(parseZoneAccess(wire, id, consoleId)).toEqual(value);
    delete wire.name;
    expect(() => parseZoneAccess(wire, id, consoleId)).toThrow();
  });
  it('preserves unconfigured and explicit public state', () => {
    expect(parseZoneAccess(value, id, consoleId).protected).toBeNull();
    expect(
      parseZoneAccess({ ...value, protected: false }, id, consoleId).protected
    ).toBe(false);
  });
  it('accepts unresolved existing requirements without inventing a catalog entry', () => {
    expect(
      parseZoneAccess(
        {
          ...value,
          requirements: [
            { capability_key: null, is_required: true, is_active_row: true },
          ],
        },
        id,
        consoleId
      ).requirements
    ).toHaveLength(1);
  });
  it.each([
    null,
    {},
    { ...value, revision: 'old' },
    { ...value, protected: 'false' },
    { ...value, requirements: null },
    {
      ...value,
      catalog: [
        { id, name: 'cap', scope: null },
        { id, name: 'cap', scope: null },
      ],
    },
  ])('rejects malformed or ambiguous responses', (bad) => {
    expect(() => parseZoneAccess(bad, id, consoleId)).toThrow();
  });
  it('rejects item and console mismatches', () => {
    expect(() => parseZoneAccess(value, consoleId, consoleId)).toThrow();
    expect(() => parseZoneAccess(value, id, id)).toThrow();
  });
});
