/* eslint-disable @typescript-eslint/no-explicit-any */
import axios, { AxiosRequestConfig } from 'axios';
import {
  impersonationHeaders,
  impersonationRevision,
  requireCurrentIdentity,
  requireReadyIdentity,
} from '../services/impersonationTransport';
import { toast } from 'sonner';
import keycloak from '../utils/keycloak-auth';
import {
  getOptionalRuntimeConfig,
  getRuntimeConfig,
} from '../config/runtimeConfig';
import { useConsoleStore } from '../store/consoleStore';
import {
  requiresMFA,
  getRequiredACR,
  ACR_LEVELS,
} from '../config/MFARequiredServices';
import { mapBackendRequestError } from './backendRequestErrors';
import { isCreditLimitError } from '../models/ExecutionCredits';
import { isLocalServiceProxyMode } from './requestAuthMode';
import {
  activeProjectId,
  isStandaloneProjectRoute,
} from '../projects/activeProject';

export const axiosClient = axios.create({
  baseURL: getRuntimeConfig('VITE_BACKEND_SERVICES_URI'),
  timeout: 600000,
});

axiosClient.interceptors.response.use((response) => {
  requireCurrentIdentity(
    (response.config as typeof response.config & { identityRevision?: number })
      .identityRevision,
    response.config.url
  );
  return response;
});

const REQUEST_PATHS = {
  query: () => getRuntimeConfig('VITE_QUERY_PATH'),
  event: () => getRuntimeConfig('VITE_EVENT_PATH'),
} as const;

export const usesLocalServiceProxy = (): boolean =>
  isLocalServiceProxyMode(
    getOptionalRuntimeConfig('VITE_CONSOLE_AUTH_MODE'),
    getRuntimeConfig('VITE_BACKEND_SERVICES_URI'),
    import.meta.env.DEV
  );

const debugRequestLifecycle = (
  direction: 'request' | 'response',
  requestType: 'event' | 'query',
  serviceType?: string
) => {
  const label = serviceType || 'unknown';

  if (direction === 'request') {
    console.info(`[${requestType}] -> ${label}`);
    return;
  }

  console.info(`[${requestType}] <- ${label}`);
};

interface MFAErrorResponse {
  response?: {
    data?: {
      error: string;
      required_acr: number;
    };
    status?: number;
  };
  code?: string;
  message?: string;
}

const isMFARequiredError = (error: any): error is MFAErrorResponse => {
  return error?.response?.data?.error === 'mfa_required';
};

const parseTokenACR = (token: string): string | null => {
  try {
    const payload = JSON.parse(atob(token.split('.')[1]));
    return payload.acr || null;
  } catch (error) {
    console.error('Failed to parse token:', error);
    return null;
  }
};

const hasRequiredACR = (
  currentACR: string | null,
  requiredACR: string
): boolean => {
  if (!currentACR) return false;

  const currentLevel = parseInt(currentACR, 10);
  const requiredLevel = parseInt(requiredACR, 10);

  return (
    !isNaN(currentLevel) &&
    !isNaN(requiredLevel) &&
    currentLevel >= requiredLevel
  );
};

const performMFAStepUp = async (
  requiredACR: string = ACR_LEVELS.LEVEL_2
): Promise<void> => {
  return new Promise((resolve, reject) => {
    try {
      keycloak.login({
        acr: {
          values: [requiredACR],
          essential: true,
        },
        acrValues: requiredACR,
        prompt: 'login',
      });

      // The login will redirect, so we resolve immediately
      // The actual token refresh will happen after redirect
      resolve();
    } catch (error) {
      console.error('MFA step-up failed:', error);
      reject(new Error('MFA step-up authentication failed'));
    }
  });
};

/**
 * Handles MFA requirement with toast notification and step-up authentication
 * @param requiredACR - The required ACR level for authentication
 * @returns Promise that resolves after MFA step-up or rejects on failure
 */
const handleMFARequirement = async (requiredACR: string): Promise<void> => {
  try {
    toast.info('Multi-factor authentication required. Redirecting...', {
      duration: 3000,
    });

    await new Promise((resolve) => setTimeout(resolve, 3000));
    await performMFAStepUp(requiredACR);
  } catch (error) {
    throw new Error('MFA authentication required but failed');
  }
};

const notifyCreditLimit = (error: Error) => {
  if (!isCreditLimitError(error)) {
    return;
  }

  toast.warning(error.message, {
    duration: 8000,
  });
};

// Generic function to get an authorization token (works for both Auth0 & Keycloak)
const getAuthorizationToken = async (
  getToken: () => Promise<string | null>
): Promise<string | undefined> => {
  const token = await getToken(); // Always get latest token
  if (!token) {
    throw new Error('Authorization token is missing');
  }
  return token;
};

// Generalized interceptor setup for any authentication provider
export const addAxiosInterceptor = (
  getToken: () => Promise<string | null>
): number => {
  const interceptorId = axiosClient.interceptors.request.use(
    async (config: any) => {
      const initiatingRevision = impersonationRevision();
      const token = await getAuthorizationToken(getToken);

      if (token) {
        const authorization = `Bearer ${token}`;
        config.headers = {
          ...config.headers,
          Authorization: authorization,
          'X-EveryArrow-Authorization': authorization,
        };
      }

      requireCurrentIdentity(initiatingRevision, config.url);
      Object.assign(config.headers, await impersonationHeaders(config.url));
      requireCurrentIdentity(initiatingRevision, config.url);
      config.identityRevision = impersonationRevision();
      return config;
    }
  );

  return interceptorId;
};

export const removeAxiosInterceptor = (interceptorId: number): void => {
  axiosClient.interceptors.request.eject(interceptorId);
};

export async function sendQuery(
  abortController: AbortController | null,
  payload: any,
  timeout?: number | null // Optional timeout parameter
) {
  return sendRequest(abortController, payload, 'query', timeout);
}

export async function sendEvent(
  abortController: AbortController | null,
  payload: any,
  timeout?: number | null // Optional timeout parameter
) {
  return sendRequest(abortController, payload, 'event', timeout);
}

const sendRequest = async (
  abortController: AbortController | null,
  payload: any,
  requestType: 'event' | 'query',
  timeout?: number | null // Optional timeout parameter
) => {
  requireReadyIdentity();
  const initiatingRevision = impersonationRevision();
  if (!abortController) abortController = new AbortController();

  const incomingParams = {
    ...(payload?.params || {}),
  };
  const currentProjectId =
    typeof window !== 'undefined' &&
    isStandaloneProjectRoute(window.location.pathname)
      ? activeProjectId()
      : null;
  if (
    currentProjectId &&
    incomingParams.project_id === undefined &&
    incomingParams.projectId === undefined
  ) {
    incomingParams.project_id = currentProjectId;
  }
  const storeConsoleId = useConsoleStore.getState().consoleId;
  const fallbackConsoleId =
    storeConsoleId || getRuntimeConfig('VITE_CONSOLE_ID') || '';
  const hasExplicitConsoleSelection =
    incomingParams.console_id !== undefined ||
    incomingParams.consoleId !== undefined ||
    incomingParams.slug !== undefined;

  payload = {
    ...(payload || {}),
    params: hasExplicitConsoleSelection
      ? incomingParams
      : {
          ...incomingParams,
          ...(fallbackConsoleId ? { console_id: fallbackConsoleId } : {}),
        },
  };

  // Check if this service requires MFA and validate token ACR before making the request
  const serviceType = payload?.type;
  const localServiceProxy = usesLocalServiceProxy();
  if (!localServiceProxy && serviceType && requiresMFA(serviceType)) {
    const requiredACR = getRequiredACR(serviceType);
    if (requiredACR && keycloak.token) {
      const currentACR = parseTokenACR(keycloak.token);
      if (!hasRequiredACR(currentACR, requiredACR)) {
        await handleMFARequirement(requiredACR);
        return;
      }
    }
  }

  try {
    let authorizationHeader: string | undefined;
    if (keycloak.authenticated) {
      try {
        await keycloak.updateToken(120);
        if (keycloak.token) {
          authorizationHeader = `Bearer ${keycloak.token}`;
        }
      } catch (error) {
        console.error('Failed to refresh token before request:', error);
      }
    }

    if (!localServiceProxy && !authorizationHeader) {
      throw new Error(
        'Authentication token unavailable for authenticated request'
      );
    }

    requireCurrentIdentity(initiatingRevision, REQUEST_PATHS[requestType]());
    debugRequestLifecycle('request', requestType, payload?.type);
    const response = await axiosClient.post(
      REQUEST_PATHS[requestType](),
      payload,
      {
        signal: abortController.signal,
        timeout: timeout || axiosClient.defaults.timeout,
        headers: authorizationHeader
          ? {
              Authorization: authorizationHeader,
              'X-EveryArrow-Authorization': authorizationHeader,
            }
          : undefined,
      } as AxiosRequestConfig
    );
    debugRequestLifecycle('response', requestType, payload?.type);
    return response.data;
  } catch (err: any) {
    // Handle MFA required error from server response
    if (isMFARequiredError(err)) {
      const requiredACR =
        err.response?.data?.required_acr?.toString() || ACR_LEVELS.LEVEL_2;
      await handleMFARequirement(requiredACR);
      return;
    }

    if (err.code === 'ERR_NETWORK' || err.code === 'ECONNABORTED') {
      throw new Error(
        'Backend request failed. Check that the Event Manager is running.'
      );
    }
    const mappedError = mapBackendRequestError(err);
    notifyCreditLimit(mappedError);
    throw mappedError;
  }
};
