import { afterEach, describe, expect, it, vi } from 'vitest';
import { getRegistrationStatus } from './registrationClient';

afterEach(() => { vi.unstubAllGlobals(); });
describe('retired registration status boundary', () => {
  it('reads status without a registration mutation', async () => {
    const request = vi.fn().mockResolvedValue({ ok: true, json: async () => ({ registered: true }) });
    vi.stubGlobal('fetch', request);
    expect(await getRegistrationStatus('/ea-registration/')).toEqual({ registered: true });
    expect(request).toHaveBeenCalledWith('/ea-registration/status', {
      method: 'GET', credentials: 'same-origin', redirect: 'error',
    });
  });
  it.each([{}, { registered: 'true' }, null])('rejects malformed status %j', async body => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => body }));
    await expect(getRegistrationStatus('/ea-registration')).rejects.toThrow();
  });
  it('keeps an unregistered installation unregistered', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: true, json: async () => ({ registered: false }) }));
    expect(await getRegistrationStatus('/ea-registration')).toEqual({ registered: false });
  });
  it('rejects external endpoints without requesting them', async () => {
    const request = vi.fn();
    vi.stubGlobal('fetch', request);
    await expect(getRegistrationStatus('//other.example')).rejects.toThrow();
    expect(request).not.toHaveBeenCalled();
  });
  it('fails closed when the server rejects status', async () => {
    vi.stubGlobal('fetch', vi.fn().mockResolvedValue({ ok: false }));
    await expect(getRegistrationStatus('/ea-registration')).rejects.toThrow();
  });
});
