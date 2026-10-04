import { describe, expect, it } from 'vitest';
import { requireEveryArrowRows } from './EveryArrowDataStore';

describe('requireEveryArrowRows', () => {
  it('accepts an array of object rows', () => {
    expect(
      requireEveryArrowRows<{ id: number }>([{ id: 1 }, { id: 2 }], 'load')
    ).toEqual([{ id: 1 }, { id: 2 }]);
  });

  it('rejects a non-array response', () => {
    expect(() => requireEveryArrowRows({ id: 1 }, 'get_jobs')).toThrow(
      'get_jobs must return an array of rows'
    );
  });

  it('rejects scalar values inside the result', () => {
    expect(() => requireEveryArrowRows([1], 'get_jobs')).toThrow(
      'get_jobs returned a value that is not a row'
    );
  });
});
