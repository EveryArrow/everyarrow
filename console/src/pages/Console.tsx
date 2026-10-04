import useSWR from 'swr';
import ImpersonationProvider, {
  useImpersonation,
} from '../components/ImpersonationProvider';
import { impersonationRevision } from '../services/impersonationTransport';
import { toast } from 'sonner';
import { useParams } from 'react-router-dom';
import { sendQuery } from '../hooks/useBackend';
import { useConsoleStore } from '../store/consoleStore';
import ConsoleHomepage from './ConsoleHomepage';
import Error500Page from '../components/Error500Page';
import Loader from '../components/Loader';
import { AuthProvider } from '../components/AuthProvider';
import SocketManager from '../components/SocketManager';
import ConnectionHealthWarmup from '../components/ConnectionHealthWarmup';
import { useMemo } from 'react';
import RouteTracker from '../components/RouteTracker';
import { useAuth } from '../components/AuthProvider';
import { unwrapResponse } from '../utils/unwrapResponse';
import type { ConsoleZoneModel } from '../models/ConsoleZoneModel';
import { getOptionalRuntimeConfig } from '../config/runtimeConfig';
import { ensureCurrentProject } from '../projects/currentProject';
import { useActiveProjectId } from '../projects/useActiveProjectId';

const DEFAULT_CONSOLE_SLUG = 'platform';

type ConsoleBootstrapPayload = {
  id?: number | string;
  cmd?: unknown;
  console?: unknown;
  zones?: unknown;
  userCmd?: ConsoleZoneModel[];
  hasOnboarded?: boolean;
};

const normalizeConsoleBootstrap = (
  raw: unknown
): ConsoleBootstrapPayload | null => {
  const unwrapped = unwrapResponse(raw);

  if (!unwrapped || typeof unwrapped !== 'object' || Array.isArray(unwrapped)) {
    return null;
  }

  const payload = unwrapped as Record<string, unknown>;
  const metadata =
    payload.cmd ??
    payload.console_metadata ??
    (payload.console || payload.zones
      ? {
          console: payload.console,
          zones: payload.zones,
        }
      : null);

  const id =
    (payload.id as number | string | undefined) ??
    (payload.console_id as number | string | undefined) ??
    (typeof payload.console === 'object' &&
    payload.console &&
    !Array.isArray(payload.console)
      ? ((payload.console as Record<string, unknown>).id as
          | number
          | string
          | undefined)
      : undefined);
  return {
    ...payload,
    ...(typeof id === 'string' || typeof id === 'number' ? { id } : {}),
    cmd: metadata ?? undefined,
  };
};

export function ConsoleDataLoader() {
  const params = useParams();
  const impersonation = useImpersonation();
  const delegated = impersonation?.view.status?.status === 'active';
  const { isAuthenticated, isInterceptorReady } = useAuth();
  const console_id = useConsoleStore((state) => state.consoleId);
  const updateConsoleId = useConsoleStore((state) => state.updateConsoleId);
  const updateConsoleUrl = useConsoleStore((state) => state.updateConsoleUrl);
  const updateConsole = useConsoleStore((state) => state.updateConsole);
  const updateConsoleMetadata = useConsoleStore(
    (state) => state.updateConsoleMetadata
  );
  const updateUserCMD = useConsoleStore((state) => state.updateUserCMD);
  const fallbackConsoleSlug =
    getOptionalRuntimeConfig('VITE_CONSOLE_SLUG') || DEFAULT_CONSOLE_SLUG;
  const projectId = useActiveProjectId();

  const swrKey = useMemo(() => {
    // Delay bootstrap calls until auth has mounted the request interceptor.
    if (!isAuthenticated || !isInterceptorReady) return null;
    if (
      !isAuthenticated ||
      !isInterceptorReady ||
      (!console_id && !params.slug)
    ) {
      if (!fallbackConsoleSlug || params.slug) {
        return null;
      }
    }

    const slug = params.slug || fallbackConsoleSlug;
    if (slug) {
      return [
        'get_console',
        { slug, ...(projectId ? { project_id: projectId } : {}) },
      ];
    }

    if (!console_id) {
      return null;
    }

    return ['get_console', { console_id }];
  }, [
    console_id,
    fallbackConsoleSlug,
    isAuthenticated,
    isInterceptorReady,
    params.slug,
    projectId,
  ]);

  const { error, isLoading } = useSWR(
    swrKey,
    async ([, params]: [string, Record<string, unknown>]) => {
      // Establish project context before loading any project-aware console data.
      // A valid remembered project wins; otherwise the backend resolves the
      // customer's protected default project.
      const revision = impersonationRevision();
      const currentProject = delegated ? null : await ensureCurrentProject();
      const response = await sendQuery(null, {
        type: 'get_console',
        params: { ...params, project_id: currentProject?.id ?? null },
      });
      const data = normalizeConsoleBootstrap(response);

      if ((data as { error?: string } | null)?.error) {
        throw new Error((data as { error?: string }).error);
      }

      const zones = Array.isArray(data?.zones)
        ? (data.zones as ConsoleZoneModel[])
        : [];

      return {
        ...data,
        userCmd: zones,
        identityRevision: revision,
      };
    },
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onSuccess: (data) => {
        if (!data?.cmd || data.identityRevision !== impersonationRevision())
          return;
        updateConsole(data);
        updateConsoleMetadata(data.cmd);
        if (typeof data.id === 'string' || typeof data.id === 'number') {
          updateConsoleId(String(data.id));
        }
        const consoleUrl =
          typeof (data as Record<string, unknown>).console_url === 'string'
            ? ((data as Record<string, unknown>).console_url as string)
            : typeof (data as Record<string, unknown>).slug === 'string'
              ? ((data as Record<string, unknown>).slug as string)
              : '';
        if (consoleUrl) {
          updateConsoleUrl(consoleUrl);
        }
        updateUserCMD(Array.isArray(data.userCmd) ? data.userCmd : []);
      },
      onError: (error) => {
        toast.error(error.message);
      },
      // Add loading state management
      onLoadingSlow: () => {
        // Optional: Add a loading message after 1 second
      },
    }
  );

  // Memoize the ConditionalConsoleHomepage to prevent unnecessary re-renders
  const MemoizedConsoleHomepage = useMemo(() => {
    const Component = () => {
      // const { authenticated } = useSocketStore();
      // return authenticated ? <ConsoleHomepage /> : <Loader />;
      return <ConsoleHomepage />;
    };
    Component.displayName = 'MemoizedConsoleHomepage';
    return Component;
  }, []);

  if (!isAuthenticated || !isInterceptorReady) return <Loader />;
  if (error && delegated)
    return (
      <div role="alert" className="p-6">
        Navigation and operation access could not be loaded for the effective
        user. No administrator menus are being reused. End impersonation above
        to return to the administrator session.
      </div>
    );
  if (error) return <Error500Page />;
  if (isLoading) return <Loader />;

  return (
    <>
      {/* Always mount socket components to keep connection logic running */}
      {!delegated &&
        (!impersonation || impersonation.view.phase === 'ready') && (
          <SocketManager />
        )}
      {!delegated &&
        (!impersonation || impersonation.view.phase === 'ready') && (
          <ConnectionHealthWarmup />
        )}
      <RouteTracker>
        <MemoizedConsoleHomepage />
      </RouteTracker>
    </>
  );
}

function Console() {
  return (
    <AuthProvider>
      <ImpersonationProvider>
        <ConsoleDataLoader />
      </ImpersonationProvider>
    </AuthProvider>
  );
}

export default Console;
