import { describe, expect, it } from 'vitest';
import { extractCreatedKey } from './apiKeyResponses';

describe('extractCreatedKey', () => {
  it.each([
    [{ key: 'ea_direct' }, 'ea_direct'],
    [{ body: { key: 'ea_body' } }, 'ea_body'],
    [{ data: { raw_key: 'ea_data' } }, 'ea_data'],
    [{ body: { data: { api_key: 'ea_nested' } } }, 'ea_nested'],
  ])(
    'extracts the one-time key from supported response shapes',
    (response, expected) => {
      expect(extractCreatedKey(response)).toBe(expected);
    }
  );

  it('does not treat metadata as a usable key', () => {
    expect(
      extractCreatedKey({ id: 'credential-id', key_prefix: 'ea_1234' })
    ).toBeNull();
  });
});
