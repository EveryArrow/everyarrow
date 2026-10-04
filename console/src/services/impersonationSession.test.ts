import { describe, it, expect, vi } from 'vitest';
import {
  ImpersonationSession,
  type ImpersonationApi,
} from './impersonationSession';
import {
  parseImpersonationStatus,
  type ImpersonationStatus,
} from './impersonationContract';
import {
  impersonationHeaders,
  impersonationRevision,
  installImpersonationTransport,
  requireCurrentIdentity,
  mayPersistPrincipalData,
  principalDraftStorage,
  requireReadyIdentity,
  mayUseRealtime,
} from './impersonationTransport';

const admin = {
  principal_id: '10000000-0000-4000-8000-000000000001',
  customer_id: '10000000-0000-4000-8000-000000000003',
  display_name: 'Administrator',
};
const target = {
  ...admin,
  principal_id: '10000000-0000-4000-8000-000000000002',
  display_name: 'Target user',
};
const idle: ImpersonationStatus = {
  status: 'none',
  can_start: true,
  administrator: admin,
};
const active: ImpersonationStatus = {
  status: 'active',
  can_start: false,
  administrator: admin,
  effective_user: target,
  administrator_id: admin.principal_id,
  effective_principal_id: target.principal_id,
  customer_id: admin.customer_id,
  session_id: '10000000-0000-4000-8000-000000000004',
  expires_at: '2000-01-01T00:00:00Z',
};
const fixture = (status: ImpersonationStatus = idle) => {
  const api: ImpersonationApi = {
    status: vi.fn().mockResolvedValue(status),
    start: vi.fn().mockResolvedValue(active),
    end: vi.fn().mockResolvedValue(undefined),
  };
  const changed = vi.fn();
  return { api, changed, session: new ImpersonationSession(api, changed) };
};

describe('impersonation service contract', () => {
  it('accepts only server-authorized eligibility and matching identity/scope', () => {
    expect(parseImpersonationStatus(idle)).toEqual(idle);
    expect(parseImpersonationStatus(active)).toEqual(active);
    for (const invalid of [
      {},
      { ...idle, can_start: 'true' },
      { ...active, can_start: true },
      { ...active, effective_principal_id: admin.principal_id },
      {
        ...active,
        effective_user: {
          ...target,
          customer_id: '10000000-0000-4000-8000-000000000099',
        },
      },
      { ...active, expires_at: 'not-a-date' },
    ])
      expect(() => parseImpersonationStatus(invalid)).toThrow();
  });
  it('does not locally decide expiry or substitute a principal in headers', async () => {
    const { session } = fixture(active);
    const headers = await session.headers(); // Deliberately old timestamp: backend status, not browser clock, is authority.
    expect(Object.keys(headers).sort()).toEqual([
      'X-EveryArrow-Impersonation',
      'X-EveryArrow-Impersonation-Request',
    ]);
    expect(headers['X-EveryArrow-Impersonation']).toBe(active.session_id);
    expect(
      (await session.headers())['X-EveryArrow-Impersonation-Request']
    ).not.toBe(headers['X-EveryArrow-Impersonation-Request']);
  });
  it('recovers an active session from the server on reload', async () => {
    const { session } = fixture(active);
    await session.check();
    expect(session.snapshot()).toMatchObject({
      phase: 'ready',
      status: active,
      revision: 1,
    });
  });
  it('pauses a remote identity change without discarding current draft identity', async () => {
    const { api, session } = fixture();
    await session.check();
    vi.mocked(api.status).mockResolvedValue(active);
    await session.check();
    expect(session.snapshot()).toMatchObject({
      phase: 'paused',
      status: idle,
      pending: active,
      revision: 1,
    });
    await expect(session.headers()).rejects.toThrow('paused');
    await session.acceptChange();
    expect(session.snapshot()).toMatchObject({
      phase: 'ready',
      status: active,
      pending: null,
      revision: 2,
    });
  });
  it('re-fetches on approval rather than trusting a pending identity', async () => {
    const { api, session } = fixture();
    await session.check();
    vi.mocked(api.status).mockResolvedValue(active);
    await session.check();
    vi.mocked(api.status).mockResolvedValue(idle);
    await session.acceptChange();
    expect(session.snapshot().status).toEqual(idle);
  });
  it('invalid sessions block operations but retain explicit end recovery', async () => {
    const { api, session } = fixture({ ...active, status: 'invalid' });
    await expect(session.headers()).rejects.toThrow('paused');
    vi.mocked(api.status).mockResolvedValue(idle);
    await session.switchIdentity('end');
    expect(api.end).toHaveBeenCalledOnce();
    expect(session.snapshot().status).toEqual(idle);
  });
  it('failed end does not silently restore administrator access', async () => {
    const { api, session } = fixture(active);
    await session.check();
    vi.mocked(api.end).mockRejectedValue(new Error('network'));
    await session.switchIdentity('end');
    expect(session.snapshot()).toMatchObject({
      phase: 'error',
      status: active,
    });
    expect(api.end).toHaveBeenCalledOnce();
  });
  it('failed start remains paused until status is verified; no mutation retry', async () => {
    const { api, session, changed } = fixture();
    await session.check();
    vi.mocked(api.start).mockRejectedValue(new Error('unknown outcome'));
    await session.switchIdentity('start', target.principal_id);
    expect(session.snapshot().phase).toBe('error');
    expect(api.start).toHaveBeenCalledOnce();
    expect(changed).toHaveBeenCalledOnce();
    vi.mocked(api.status).mockResolvedValue(active);
    await session.check();
    expect(session.snapshot().phase).toBe('paused');
    expect(session.snapshot().pending).toEqual(active);
  });
  it('requires start and a fresh status to agree with the selected target', async () => {
    const { session } = fixture();
    await session.check();
    await session.switchIdentity('start', target.principal_id);
    expect(session.snapshot().phase).toBe('error'); // Start returned active, status still none.
  });
  it('successfully switches only after authoritative confirmation', async () => {
    const { api, session } = fixture();
    await session.check();
    vi.mocked(api.status).mockResolvedValue(active);
    await session.switchIdentity('start', target.principal_id);
    expect(session.snapshot()).toMatchObject({
      phase: 'ready',
      status: active,
      revision: 2,
    });
  });
  it('failed status blocks even previously valid sessions', async () => {
    const { api, session } = fixture(active);
    await session.check();
    vi.mocked(api.status).mockRejectedValue(new Error('offline'));
    await expect(session.headers()).rejects.toThrow();
    expect(session.snapshot().phase).toBe('error');
  });
  it('rejects late identity responses and keeps control recovery outside the gate', async () => {
    const { api, session } = fixture();
    const uninstall = installImpersonationTransport(session);
    try {
      await impersonationHeaders('/event');
      const revision = impersonationRevision();
      vi.mocked(api.status).mockResolvedValue(active);
      await session.check();
      expect(() => requireCurrentIdentity(revision, '/event')).toThrow(
        'previous identity'
      );
      expect(await impersonationHeaders('/security/impersonation/end')).toEqual(
        {}
      );
      expect(mayPersistPrincipalData()).toBe(false);
    } finally {
      uninstall();
    }
  });
  it('does not invalidate in-flight results for unchanged status polls', async () => {
    const { session } = fixture();
    const uninstall = installImpersonationTransport(session);
    try {
      await session.check();
      const revision = impersonationRevision();
      await session.check();
      expect(() => requireCurrentIdentity(revision, '/query')).not.toThrow();
    } finally {
      uninstall();
    }
  });
  it('ignores an old status response arriving after an approved switch', async () => {
    const { api, session } = fixture();
    await session.check();
    let resolve!: (value: ImpersonationStatus) => void;
    vi.mocked(api.status)
      .mockImplementationOnce(
        () =>
          new Promise((done) => {
            resolve = done;
          })
      )
      .mockResolvedValue(active);
    const old = session.check();
    await session.switchIdentity('start', target.principal_id);
    resolve(idle);
    await old;
    expect(session.snapshot().status).toEqual(active);
  });
  it('blocks cleanup/autosave and realtime while the identity boundary replaces old views', async () => {
    const { api } = fixture(active);
    const session = new ImpersonationSession(api, () => {}, true);
    const uninstall = installImpersonationTransport(session);
    try {
      await session.check();
      expect(session.snapshot().phase).toBe('applying');
      expect(() => requireReadyIdentity()).toThrow();
      expect(mayUseRealtime()).toBe(false);
      await expect(impersonationHeaders('/event')).rejects.toThrow();
      session.acknowledgeIdentity();
      expect(() => requireReadyIdentity()).not.toThrow();
      expect(mayUseRealtime()).toBe(false); // Delegation never enables worker transports.
    } finally {
      uninstall();
    }
  });
  it('does not persist target draft data or overwrite the previous draft while paused', async () => {
    const { session } = fixture(active);
    const uninstall = installImpersonationTransport(session);
    const storage = {
      getItem: vi.fn(() => 'previous draft'),
      setItem: vi.fn(),
      removeItem: vi.fn(),
    };
    const guarded = principalDraftStorage(storage);
    try {
      guarded.setItem('draft', 'transition data');
      await session.check();
      guarded.setItem('draft', 'target data');
      expect(storage.setItem).not.toHaveBeenCalled();
      expect(guarded.getItem('draft')).toBe('previous draft');
      guarded.removeItem('draft');
      expect(storage.removeItem).toHaveBeenCalledWith('draft');
    } finally {
      uninstall();
    }
  });
});
