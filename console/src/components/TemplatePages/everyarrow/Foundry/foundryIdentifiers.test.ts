import { describe, expect, it } from 'vitest';
import {
  getPostgresIdentifierError,
  isValidPostgresIdentifier,
} from './foundryIdentifiers';

describe('PostgreSQL identifiers', () => {
  it('accepts schema-safe names', () => {
    expect(isValidPostgresIdentifier('e_com_demo')).toBe(true);
    expect(isValidPostgresIdentifier('_private2')).toBe(true);
  });

  it('rejects names PostgreSQL materialization cannot use', () => {
    expect(isValidPostgresIdentifier('e-com-demo')).toBe(false);
    expect(isValidPostgresIdentifier('2demo')).toBe(false);
    expect(getPostgresIdentifierError('e-com-demo')).toContain('underscores');
  });

  it('rejects identifiers longer than PostgreSQL preserves', () => {
    const name = `schema_${'a'.repeat(57)}`;
    expect(name).toHaveLength(64);
    expect(isValidPostgresIdentifier(name)).toBe(false);
    expect(getPostgresIdentifierError(name)).toContain('63');
  });
});
