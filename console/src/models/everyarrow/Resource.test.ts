import { describe, expect, it } from 'vitest';
import { resourceServerTypeInfo } from './Resource';

describe('resource server type presentation', () => {
  it('retains a legacy registry identity', () => {
    expect(resourceServerTypeInfo({ id: 7, name: 'PostgreSQL' })).toEqual({
      id: 7, name: 'PostgreSQL',
    });
  });

  it('shows a discovery FADS name without inventing a registry ID', () => {
    expect(resourceServerTypeInfo('Database')).toEqual({ id: null, name: 'Database' });
  });

  it('keeps absent type information absent', () => {
    expect(resourceServerTypeInfo(undefined)).toEqual({ id: null, name: null });
    expect(resourceServerTypeInfo(null)).toEqual({ id: null, name: null });
  });
});
