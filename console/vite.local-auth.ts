export type ConsoleAuthMode = 'oidc' | 'local_service_key';

interface LocalServiceProxyInput {
  command: 'serve' | 'build';
  serverAuthMode?: string;
  browserAuthMode?: string;
  proxyTarget: string;
  serviceApiKey?: string;
}

export interface LocalServiceProxyConfig {
  mode: ConsoleAuthMode;
  proxyHeaders?: Record<string, string>;
}

const resolveAuthMode = (value: string | undefined): ConsoleAuthMode => {
  const normalized = value?.trim().toLowerCase() || 'oidc';
  if (normalized === 'oidc' || normalized === 'local_service_key') {
    return normalized;
  }

  throw new Error(`Unsupported Console authentication mode: ${normalized}`);
};

export const isLoopbackHostname = (hostname: string): boolean => {
  const normalized = hostname.trim().toLowerCase();
  return (
    normalized === 'localhost' ||
    normalized === '::1' ||
    normalized === '[::1]' ||
    /^127(?:\.\d{1,3}){3}$/.test(normalized)
  );
};

export const assertLoopbackServerHost = (
  host: string | boolean | undefined
): void => {
  if (host === undefined || host === false) {
    return;
  }

  if (host === true || !isLoopbackHostname(host)) {
    throw new Error(
      'local_service_key requires the Vite server to listen on a loopback host'
    );
  }
};

export const resolveLocalServiceProxy = ({
  command,
  serverAuthMode,
  browserAuthMode,
  proxyTarget,
  serviceApiKey,
}: LocalServiceProxyInput): LocalServiceProxyConfig => {
  const mode = resolveAuthMode(serverAuthMode);
  const publicMode = resolveAuthMode(browserAuthMode);
  if (mode !== publicMode) {
    throw new Error(
      `Console server authentication mode (${mode}) does not match browser mode (${publicMode})`
    );
  }

  if (mode === 'oidc') {
    return { mode };
  }

  if (command !== 'serve') {
    throw new Error(
      'local_service_key is available only from the Vite development server'
    );
  }

  let target: URL;
  try {
    target = new URL(proxyTarget);
  } catch {
    throw new Error(
      'local_service_key requires a valid Event Manager proxy URL'
    );
  }

  if (target.protocol !== 'http:' || !isLoopbackHostname(target.hostname)) {
    throw new Error(
      'local_service_key requires an HTTP Event Manager target on a loopback host'
    );
  }

  const apiKey = serviceApiKey?.trim();
  if (!apiKey) {
    throw new Error(
      'local_service_key requires EA_CONSOLE_LOCAL_SERVICE_API_KEY'
    );
  }

  return {
    mode,
    proxyHeaders: {
      'x-api-key': apiKey,
    },
  };
};
