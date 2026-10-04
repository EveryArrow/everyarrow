export type ConsoleAuthMode = 'oidc' | 'local_service_key';

export const resolveConsoleAuthMode = (
  configuredMode: string | undefined
): ConsoleAuthMode => {
  const normalized = configuredMode?.trim().toLowerCase() || 'oidc';
  if (normalized === 'oidc' || normalized === 'local_service_key') {
    return normalized;
  }

  throw new Error(`Unsupported Console authentication mode: ${normalized}`);
};

const isLoopbackBackend = (backendServicesUri: string): boolean => {
  try {
    const backend = new URL(backendServicesUri);
    return (
      backend.protocol === 'http:' &&
      (backend.hostname === 'localhost' ||
        backend.hostname === '127.0.0.1' ||
        backend.hostname === '[::1]')
    );
  } catch {
    return false;
  }
};

export const isLocalServiceProxyMode = (
  configuredMode: string | undefined,
  backendServicesUri: string,
  isDevelopment: boolean
): boolean => {
  const mode = resolveConsoleAuthMode(configuredMode);
  if (mode === 'oidc') {
    return false;
  }

  if (!isDevelopment) {
    throw new Error('local_service_key is unavailable in production builds');
  }
  if (!isLoopbackBackend(backendServicesUri)) {
    throw new Error('local_service_key requires a loopback Console proxy URL');
  }

  return true;
};
