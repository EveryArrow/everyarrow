import { describe, expect, it } from 'vitest';
import { normalizeUserCMD } from './consoleStore';

const zones = [
  {
    id: 'zone-1',
    console_zone_objects: [],
  },
];

describe('normalizeUserCMD', () => {
  it('wraps the API zone-array response in the console details shape', () => {
    expect(normalizeUserCMD(zones)).toEqual({ zones });
  });

  it('preserves an existing console details response', () => {
    expect(normalizeUserCMD({ zones })).toEqual({ zones });
  });

  it('normalizes a serialized zone-array response', () => {
    expect(normalizeUserCMD(JSON.stringify(zones))).toEqual({ zones });
  });
});
