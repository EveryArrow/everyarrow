import { identityKey, type ImpersonationStatus } from './impersonationContract';

export interface ImpersonationApi {
  status(): Promise<ImpersonationStatus>;
  start(target: string): Promise<ImpersonationStatus>;
  end(): Promise<void>;
}
export type SessionView = {
  phase: 'checking' | 'applying' | 'ready' | 'paused' | 'error';
  status: ImpersonationStatus | null;
  pending: ImpersonationStatus | null;
  revision: number;
  error: string | null;
};

/** Server status is authority. This coordinator only gates UI/transport and protects drafts. */
export class ImpersonationSession {
  private view: SessionView = {
    phase: 'checking',
    status: null,
    pending: null,
    revision: 0,
    error: null,
  };
  private listeners = new Set<() => void>();
  private request: Promise<void> | null = null;
  private serial = 0;
  private changing = false;
  constructor(
    private api: ImpersonationApi,
    private changed: () => void = () => {},
    private deferAdoption = false
  ) {}
  snapshot = () => this.view;
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => {
      this.listeners.delete(listener);
    };
  };
  private publish(patch: Partial<SessionView>) {
    const next = { ...this.view, ...patch };
    if (JSON.stringify(next) === JSON.stringify(this.view)) return;
    this.view = next;
    this.listeners.forEach((listener) => listener());
  }
  private receive(status: ImpersonationStatus, approved: boolean) {
    const previous = this.view.status;
    const different =
      !previous || identityKey(previous) !== identityKey(status);
    if (!previous || approved) {
      this.publish({
        status,
        pending: null,
        phase:
          this.deferAdoption && different
            ? 'applying'
            : status.status === 'invalid'
              ? 'paused'
              : 'ready',
        revision: this.view.revision + (different ? 1 : 0),
        error: null,
      });
    } else if (different) {
      this.publish({
        pending: status,
        phase: 'paused',
        error:
          'The session changed. Confirm before discarding unfinished edits and switching identity.',
      });
    } else {
      this.publish({
        status,
        pending: null,
        phase: status.status === 'invalid' ? 'paused' : 'ready',
        error: null,
      });
    }
  }
  check = (): Promise<void> => {
    if (this.changing || this.view.phase === 'applying')
      return Promise.resolve();
    if (this.request) return this.request;
    const serial = this.serial;
    this.request = this.api
      .status()
      .then((status) => {
        if (serial === this.serial) this.receive(status, false);
      })
      .catch(() => {
        if (serial === this.serial)
          this.publish({
            phase: 'error',
            error:
              'Unable to verify your Console session. Retry to reconnect. Protected actions remain paused.',
          });
      })
      .finally(() => {
        this.request = null;
      });
    return this.request;
  };
  async headers(): Promise<Record<string, string>> {
    if (this.changing) throw new Error('Identity change in progress.');
    await this.check();
    if (this.view.phase !== 'ready' || !this.view.status)
      throw new Error('Access is paused until the server session is verified.');
    return this.view.status.status === 'active'
      ? {
          'X-EveryArrow-Impersonation': this.view.status.session_id,
          'X-EveryArrow-Impersonation-Request': crypto.randomUUID(),
        }
      : {};
  }
  async switchIdentity(action: 'start' | 'end', target?: string) {
    if (this.changing) return;
    this.changing = true;
    this.serial++;
    this.publish({ phase: 'checking', error: null });
    try {
      if (action === 'start') {
        if (!target) throw new Error('Select a target user.');
        const result = await this.api.start(target);
        if (
          result.status !== 'active' ||
          result.effective_principal_id !== target
        )
          throw new Error('Start was not confirmed.');
      } else await this.api.end();
      const status = await this.api.status();
      if (
        (action === 'end' && status.status !== 'none') ||
        (action === 'start' &&
          (status.status !== 'active' ||
            status.effective_principal_id !== target))
      ) {
        throw new Error('Identity switch was not confirmed.');
      }
      this.receive(status, true);
    } catch {
      this.publish({
        phase: 'error',
        error: `${action === 'start' ? 'Start' : 'End'} could not be confirmed. No operation was retried. Verify status before continuing.`,
      });
    } finally {
      this.changing = false;
      this.changed();
    }
  }
  /** Caller obtained explicit consent; re-fetch, never adopt a broadcast/cached pending identity. */
  async acceptChange() {
    if (this.changing) return;
    this.serial++;
    this.changing = true;
    this.publish({ phase: 'checking', error: null });
    try {
      this.receive(await this.api.status(), true);
    } catch {
      this.publish({
        phase: 'error',
        error: 'Session status could not be verified. Access remains paused.',
      });
    } finally {
      this.changing = false;
    }
  }
  acknowledgeIdentity() {
    if (this.view.phase === 'applying')
      this.publish({
        phase: this.view.status?.status === 'invalid' ? 'paused' : 'ready',
      });
  }
  invalidate() {
    this.serial++;
    this.publish({
      phase: 'paused',
      error: 'Session change detected. Verifying with the server.',
    });
    void this.check();
  }
}
