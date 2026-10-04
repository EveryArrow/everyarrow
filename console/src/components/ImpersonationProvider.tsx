import {
  createContext,
  useContext,
  useEffect,
  useLayoutEffect,
  useMemo,
  useRef,
  useState,
  useSyncExternalStore,
} from 'react';
import { SWRConfig } from 'swr';
import { useNavigate } from 'react-router-dom';
import { useAuth } from './AuthProvider';
import { confirmAction } from './confirm-action';
import { impersonationApi } from '../services/impersonation';
import {
  ImpersonationSession,
  type SessionView,
} from '../services/impersonationSession';
import { installImpersonationTransport } from '../services/impersonationTransport';
import { useUserStore } from '../store/userStore';
import { useSocketStore } from '../store/socketStore';
import { resetConsoleIdentity } from '../services/resetConsoleIdentity';
import { usesLocalServiceProxy } from '../hooks/useBackend';
import Loader from './Loader';

type SessionContext = {
  view: SessionView;
  start: (target: string, name: string) => Promise<void>;
};
const Context = createContext<SessionContext | null>(null);
export const useImpersonation = () => useContext(Context);
const channelName = 'everyarrow-session-changed';

export function ImpersonationBanner({
  view,
  end,
  retry,
  accept,
}: {
  view: SessionView;
  end: () => void;
  retry: () => void;
  accept: () => void;
}) {
  const status = view.pending ?? view.status;
  const delegated = status?.status === 'active' || status?.status === 'invalid';
  if (status?.status === 'none' && view.phase === 'ready') return null;
  return (
    <section
      aria-label={delegated ? 'Impersonation session' : 'Console session'}
      className="sticky top-0 z-[1000] shrink-0 border-b border-amber-500 bg-amber-50 p-3 text-slate-900"
    >
      <p role="status" aria-live="polite">
        {status && status.status !== 'none' ? (
          <>
            Acting as <strong>{status.effective_user.display_name}</strong> —
            Administrator: {status.administrator.display_name}. Actions make
            real changes.
          </>
        ) : view.phase === 'error' ? (
          'Console connection needs attention.'
        ) : (
          'Verifying your Console session.'
        )}
        {status?.status === 'invalid' &&
          ' The server reports this session is invalid. End impersonation to recover.'}
      </p>
      {view.error && <p role="alert">{view.error}</p>}
      {view.phase !== 'ready' && view.status && (
        <p>Access is paused. Unfinished edits have not been discarded.</p>
      )}
      <div className="mt-2 flex flex-wrap gap-3">
        {delegated && (
          <button
            type="button"
            onClick={end}
            disabled={view.phase === 'checking' || view.phase === 'applying'}
            className="rounded border border-slate-600 px-3 py-1"
          >
            End impersonation
          </button>
        )}
        {view.phase !== 'ready' && (
          <button
            type="button"
            onClick={retry}
            disabled={view.phase === 'checking' || view.phase === 'applying'}
            className="rounded border px-3 py-1"
          >
            Verify status
          </button>
        )}
        {view.pending && (
          <button
            type="button"
            onClick={accept}
            className="rounded border px-3 py-1"
          >
            Continue with server identity
          </button>
        )}
      </div>
    </section>
  );
}

function IdentityWorkspace({
  children,
  revision,
}: {
  children: React.ReactNode;
  revision: number;
}) {
  const cache = useMemo(() => new Map(), [revision]);
  return <SWRConfig value={{ provider: () => cache }}>{children}</SWRConfig>;
}

export default function ImpersonationProvider({
  children,
}: {
  children: React.ReactNode;
}) {
  const { isAuthenticated, isInterceptorReady } = useAuth();
  const navigate = useNavigate();
  const broadcast = useRef<BroadcastChannel | null>(null);
  const [session] = useState(
    () =>
      new ImpersonationSession(
        impersonationApi,
        () => broadcast.current?.postMessage('changed'),
        true
      )
  );
  const view = useSyncExternalStore(session.subscribe, session.snapshot);
  const [appliedRevision, setAppliedRevision] = useState(0);
  const applied = useRef(0);
  const local = usesLocalServiceProxy();

  useEffect(() => {
    if (local || !isAuthenticated || !isInterceptorReady) return;
    const uninstall = installImpersonationTransport(session);
    if (typeof BroadcastChannel !== 'undefined') {
      const channel = new BroadcastChannel(channelName);
      channel.onmessage = (event) => {
        if (event.data === 'changed') session.invalidate();
      };
      broadcast.current = channel;
    }
    const check = () => {
      if (!document.hidden) void session.check();
    };
    window.addEventListener('focus', check);
    document.addEventListener('visibilitychange', check);
    const interval = window.setInterval(check, 15000);
    void session.check();
    return () => {
      uninstall();
      broadcast.current?.close();
      broadcast.current = null;
      clearInterval(interval);
      window.removeEventListener('focus', check);
      document.removeEventListener('visibilitychange', check);
    };
  }, [session, local, isAuthenticated, isInterceptorReady]);

  useLayoutEffect(() => {
    const status = view.status;
    if (!status || applied.current === view.revision) return;
    const switched = applied.current > 0 || status.status !== 'none';
    resetConsoleIdentity(switched);
    useUserStore.setState({
      userInfo:
        status.status === 'none'
          ? { ...status.administrator }
          : { ...status.effective_user },
      hasOnboarded: false,
    });
    applied.current = view.revision;
    setAppliedRevision(view.revision);
    if (switched) navigate('/', { replace: true });
  }, [view.status, view.revision, navigate]);

  useEffect(() => {
    if (view.phase === 'applying' && appliedRevision === view.revision)
      session.acknowledgeIdentity();
  }, [view.phase, view.revision, appliedRevision, session]);

  useEffect(() => {
    if (view.phase !== 'ready' || view.status?.status !== 'none') {
      useSocketStore.getState().disconnectSocket();
      useSocketStore.getState().clearMessageQueue();
    }
  }, [view.phase, view.status?.status]);

  const start = async (target: string, name: string) => {
    if (
      !(await confirmAction(
        `Act as ${name}?\n\nYou will make real changes using this user's access. Unfinished edits will be discarded when the switch succeeds.`,
        'Act as user'
      ))
    )
      return;
    await session.switchIdentity('start', target);
  };
  const end = async () => {
    if (
      !(await confirmAction(
        'End impersonation and restore the administrator session? Unfinished edits will be discarded only after the server confirms the switch.',
        'End impersonation'
      ))
    )
      return;
    await session.switchIdentity('end');
  };
  const accept = async () => {
    if (
      await confirmAction(
        'Discard unfinished edits and load the identity confirmed by the server?',
        'Session changed'
      )
    )
      await session.acceptChange();
  };
  if (local) return <>{children}</>;
  const paused = view.phase !== 'ready';
  const banner = (
    <ImpersonationBanner
      view={view}
      end={() => {
        void end();
      }}
      retry={() => {
        void session.check();
      }}
      accept={() => {
        void accept();
      }}
    />
  );
  if (
    (appliedRevision === 0 && view.phase !== 'error') ||
    view.phase === 'applying'
  ) {
    return <Loader />;
  }
  if (appliedRevision === 0) {
    return (
      <div className="min-h-screen bg-slate-50 text-slate-900">
        <header className="flex items-center gap-3 bg-slate-900 px-6 py-4 text-white">
          <img src="/images/logo.svg" alt="EveryArrow" className="h-10 w-10" />
          <span className="text-xl font-semibold">EveryArrow Console</span>
        </header>
        <main className="mx-auto max-w-2xl px-6 py-16">
          <h1 className="mb-4 text-2xl font-semibold">
            Unable to connect to your workspace
          </h1>
          <p className="mb-6">
            We need to confirm your signed-in session before loading your
            workspace.
          </p>
          {banner}
        </main>
      </div>
    );
  }
  return (
    <Context.Provider value={{ view, start }}>
      {banner}
      {/* Keep drafts mounted during passive changes/failures. Network admission is independently gated. */}
      <div
        ref={(element) => {
          if (element) element.inert = paused;
        }}
        aria-disabled={paused || undefined}
        className={`min-h-0 w-full flex-1 ${paused ? 'pointer-events-none opacity-50' : ''}`}
      >
        <IdentityWorkspace key={appliedRevision} revision={appliedRevision}>
          {children}
        </IdentityWorkspace>
      </div>
    </Context.Provider>
  );
}
