import { expect, it, vi } from 'vitest';
import useLastVisitedUrl from './useLastVisitedUrl';
import { sendQuery } from './useBackend';
import { mayPersistPrincipalData } from '../services/impersonationTransport';
vi.mock('./useBackend', () => ({ sendQuery: vi.fn() }));
vi.mock('../services/impersonationTransport', () => ({
  mayPersistPrincipalData: vi.fn(),
}));
it('does not fetch remembered navigation during delegation or an identity transition', async () => {
  vi.mocked(mayPersistPrincipalData).mockReturnValue(false);
  expect(await useLastVisitedUrl().getLastVisitedUrl()).toBeNull();
  expect(sendQuery).not.toHaveBeenCalled();
});
