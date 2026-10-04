import { expect, it } from 'vitest';
import { needsExactNumberText, parseFoundryDisplayJson } from './foundryJson';

it('keeps precise numbers as display text without changing strings or ordinary numbers', () => {
  expect(parseFoundryDisplayJson('{"id":9007199254740993,"amount":123456789012345.6789,"nested":[1e400,0.10000000000000001],"count":3,"price":0.5,"label":"9007199254740993","escaped":"\\"123"}'))
    .toEqual({ id: '9007199254740993', amount: '123456789012345.6789', nested: ['1e400', '0.10000000000000001'],
      count: 3, price: 0.5, label: '9007199254740993', escaped: '"123' });
});

it('detects precise numeric tokens without treating strings as numbers', () => {
  expect(needsExactNumberText('{"id":9007199254740993}')).toBe(true);
  expect(needsExactNumberText('{"data":{"value":123456789012345.6789}}')).toBe(true);
  expect(needsExactNumberText('{"9007199254740993":"123456789012345.6789","value":2}')).toBe(false);
});

it.each(['{"value":01}', '{"value":NaN}', '{"value":1e}', '{"value":1,}'])(
  'does not repair invalid JSON %s while projecting numbers', json => {
    expect(() => parseFoundryDisplayJson(json)).toThrow();
  });
