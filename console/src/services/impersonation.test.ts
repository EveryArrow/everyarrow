import { beforeEach, expect, it, vi } from 'vitest';
const { post } = vi.hoisted(() => ({ post: vi.fn() }));
vi.mock('../hooks/useBackend', () => ({ axiosClient: { post } }));
import { impersonationApi } from './impersonation';

beforeEach(() => post.mockReset());
it('sends only the target selector to the canonical start route and rejects malformed identity metadata', async () => {
  post.mockResolvedValue({ data: { status: 'active' } });
  await expect(
    impersonationApi.start('10000000-0000-4000-8000-000000000001')
  ).rejects.toThrow();
  expect(post).toHaveBeenCalledExactlyOnceWith(
    '/security/impersonation/start',
    {
      target_principal_id: '10000000-0000-4000-8000-000000000001',
    },
    { timeout: 15000 }
  );
});
it('queries status without a browser-selected identity', async () => {
  post.mockResolvedValue({
    data: {
      status: 'none',
      can_start: true,
      administrator: {
        principal_id: '10000000-0000-4000-8000-000000000001',
        customer_id: '10000000-0000-4000-8000-000000000002',
        display_name: 'Administrator',
      },
    },
  });
  expect((await impersonationApi.status()).status).toBe('none');
  expect(post).toHaveBeenCalledExactlyOnceWith(
    '/security/impersonation/status',
    {},
    { timeout: 15000 }
  );
});
it('requires explicit server confirmation of end and never retries a failed mutation', async () => {
  post.mockResolvedValueOnce({ data: { status: 'none' } });
  await expect(impersonationApi.end()).rejects.toThrow('End was not confirmed');
  expect(post).toHaveBeenCalledExactlyOnceWith(
    '/security/impersonation/end',
    {},
    { timeout: 15000 }
  );
  post.mockResolvedValueOnce({ data: { status: 'ended' } });
  await expect(impersonationApi.end()).resolves.toBeUndefined();
});
