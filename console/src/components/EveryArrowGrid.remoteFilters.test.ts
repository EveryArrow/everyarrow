import { describe, expect, it } from 'vitest';
import { everyArrowFilterFromTabulator } from './EveryArrowGrid';
describe('remote header filter events', () => {
  it.each(['needle', 0, false])('preserves the server filter value %s', (value) => {
    expect(everyArrowFilterFromTabulator({ field: 'value', type: () => true, value }, 'remote'))
      .toEqual({ field: 'value', operator: 'equals', value });
  });
  it('does not reinterpret arbitrary local functions', () => {
    expect(everyArrowFilterFromTabulator({ field: 'value', type: () => true, value: 1 })).toBeUndefined();
  });
});
