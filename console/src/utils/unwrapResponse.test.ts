import { describe, expect, it } from 'vitest';

import { unwrapArrayResponse, unwrapResponse } from './unwrapResponse';

describe('unwrapArrayResponse', () => {
  it('accepts direct and wrapped arrays', () => {
    expect(unwrapArrayResponse([1, 2], 'Loading values')).toEqual([1, 2]);
    expect(
      unwrapArrayResponse({ body: { data: '["local"]' } }, 'Loading values')
    ).toEqual(['local']);
  });

  it('turns backend error payloads into actionable errors', () => {
    expect(() =>
      unwrapArrayResponse(
        { body: { error: 'Invalid service API key' } },
        'Loading Perch environments'
      )
    ).toThrow('Loading Perch environments failed: Invalid service API key');
  });

  it('unwraps nested Axios orchestration responses', () => {
    const groups = [{ id: 'group-id', name: 'Demo Orchestration' }];

    expect(
      unwrapResponse({
        data: {
          body: {
            data: JSON.stringify(groups),
          },
        },
      })
    ).toEqual(groups);
  });
});
