import { describe, expect, it } from 'vitest';
import { suggestTargetFieldName, targetFieldNameError } from './fieldNameRules';

const bigQuery = { allowed_character_pattern: String.raw`[\p{L}\p{N}\p{Pc}\p{Pd}\p{M}\p{Z}\x09-\x0D\x85&%=+:\x27<>#|]` };

describe('connector field characters', () => {
  it.each([
    ['[a-zA-Z_.-]', 'a/b', 'a-b'],
    ['[a-zA-Z_.]', 'a/b', 'a_b'],
    ['[a-zA-Z.]', 'a/b', 'a.b'],
    ['[a-zA-Z]', 'a/b', 'a/b'],
  ])('uses replacement priority for %s', (pattern, source, target) => {
    expect(suggestTargetFieldName(source, { allowed_character_pattern: pattern })).toBe(target);
  });
  it('preserves flexible characters and replaces forbidden ones', () => {
    expect(suggestTargetFieldName('Emp.StartDate', bigQuery)).toBe('Emp-StartDate');
    expect(suggestTargetFieldName('Name.Prefix', bigQuery)).toBe('Name-Prefix');
    expect(suggestTargetFieldName('客户 e\u0301 𐐀-a_b%z', bigQuery)).toBe('客户 e\u0301 𐐀-a_b%z');
    expect(suggestTargetFieldName('a😀b', bigQuery)).toBe('a-b');
    expect(targetFieldNameError('Emp.StartDate', bigQuery)).toContain('does not allow');
    expect(targetFieldNameError('Emp-StartDate', bigQuery)).toBeUndefined();
  });
  it('preserves unknown and quoted PostgreSQL names', () => {
    expect(suggestTargetFieldName('Emp.StartDate', undefined)).toBe('Emp.StartDate');
    expect(suggestTargetFieldName('Emp.StartDate', { allowed_character_pattern: String.raw`[^\x00]` })).toBe('Emp.StartDate');
  });
});
