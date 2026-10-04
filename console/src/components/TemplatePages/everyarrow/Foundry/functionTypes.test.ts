import { describe, expect, it } from 'vitest';
import { DEFAULT_FUNCTIONS, toggleFoundryFunction } from './functionTypes';

describe('exclusive Foundry service choices', () => {
  it('defaults to Upsert and Hard Delete while including ordinary operations', () => {
    expect(DEFAULT_FUNCTIONS).toEqual([
      'upsert',
      'hard_delete',
      'update_list',
      'select_one',
      'select_all',
      'select_by_fk',
      'select_many',
      'count',
      'count_by_fk',
      'exists',
    ]);
  });
  it('switches write modes and retains ordinary operations', () => {
    expect(
      toggleFoundryFunction(['insert', 'update', 'count'], 'upsert')
    ).toEqual(['count', 'upsert']);
    expect(toggleFoundryFunction(['upsert', 'count'], 'insert')).toEqual([
      'count',
      'insert',
      'update',
    ]);
  });
  it('switches deletion modes and retains ordinary operations', () => {
    expect(
      toggleFoundryFunction(['select_all', 'delete'], 'hard_delete')
    ).toEqual(['select_all', 'hard_delete']);
    expect(
      toggleFoundryFunction(['select_all', 'hard_delete'], 'delete')
    ).toEqual(['select_all', 'delete']);
  });
});
