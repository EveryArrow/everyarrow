import { beforeEach, describe, expect, it, vi } from 'vitest';

const { mutateCache } = vi.hoisted(() => ({ mutateCache: vi.fn() }));

vi.mock('swr', () => ({ default: vi.fn(), mutate: mutateCache }));
vi.mock('sonner', () => ({ toast: { error: vi.fn() } }));
vi.mock('./projectConnectionService', () => ({
  listProjectConnections: vi.fn(),
}));

import { refreshProjectConnectionCaches } from './useProjectConnections';

describe('project connection cache refresh', () => {
  beforeEach(() => mutateCache.mockReset());

  it('refreshes the project association and shared connection caches', async () => {
    await refreshProjectConnectionCaches(mutateCache, 'project-1');

    expect(mutateCache).toHaveBeenNthCalledWith(1, [
      'project-connections',
      'project-1',
    ]);
    expect(mutateCache).toHaveBeenNthCalledWith(2, expect.any(Function));
    const predicate = mutateCache.mock.calls[1][0] as (key: unknown) => boolean;
    expect(predicate(['get_customer_servers', {}])).toBe(true);
    expect(predicate(['other-key'])).toBe(false);
  });
});
