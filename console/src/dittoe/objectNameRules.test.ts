import { describe, expect, it } from 'vitest';
import { objectNameError, objectNameRulesSchema } from './objectNameRules';

describe('connector-owned naming rules', () => {
  const rules = { min_length: 1, max_length: 5, allowed_characters: 'abc-', message: 'Invalid object name' };
  it('does not impose a universal hyphen restriction', () => {
    expect(objectNameError('a-b', rules)).toBeNull();
    expect(objectNameError('a/b', rules)).toBe(rules.message);
    expect(objectNameError('', rules)).toBe(rules.message);
    expect(objectNameError('aaaaaa', rules)).toBe(rules.message);
  });
  it('preserves absent-rule compatibility and rejects malformed descriptors', () => {
    expect(objectNameError('unchanged name')).toBeNull();
    expect(objectNameRulesSchema.safeParse({ ...rules, min_length: 6 }).success).toBe(false);
    expect(objectNameRulesSchema.safeParse({ ...rules, pattern: '(a+)+$' }).success).toBe(false);
  });
});
