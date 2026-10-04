// Runtime configuration utility
// This allows environment variables to be loaded at runtime instead of build time

interface RuntimeConfig {
  VITE_BACKEND_SERVICES_URI: string;
  VITE_CONSOLE_ID: string;
  VITE_CONSOLE_SLUG?: string;
  VITE_QUERY_PATH: string;
  VITE_EVENT_PATH: string;
  VITE_FOUNDRY_QUERY_PATH?: string;
  VITE_FOUNDRY_EVENT_PATH?: string;
  VITE_KEYCLOAK_CLIENT_ID: string;
  VITE_KEYCLOAK_REALM: string;
  VITE_KEYCLOAK_URL: string;
  VITE_SOCKET_URI: string;
  VITE_SOCKET_SERVER_PATH: string;
  VITE_BACKEND_LAMBDA_API_KEY: string;
  VITE_BACKEND_LAMBDA_INSTANCE_ID: string;
  VITE_BACKEND_LAMBDA_URI: string;
  VITE_STRIPE_PUBLISHABLE_KEY?: string;
  VITE_ENABLE_DEBUG?: string;
  VITE_EVENT_MANAGER_SURFACE?: string;
  VITE_CONSOLE_AUTH_MODE?: string;
  VITE_REGISTRATION_REQUIRED?: string;
  VITE_REGISTRATION_PATH?: string;
}

type RuntimeConfigSource = Partial<Record<keyof RuntimeConfig, unknown>>;

declare global {
  interface Window {
    __RUNTIME_CONFIG__?: RuntimeConfig;
  }
}

export const resolveRuntimeConfigValue = (
  key: keyof RuntimeConfig,
  runtimeConfig: RuntimeConfigSource | undefined,
  developmentOverrides: RuntimeConfigSource | undefined,
  isDevelopment: boolean
): string | undefined => {
  const developmentValue = isDevelopment
    ? developmentOverrides?.[key]
    : undefined;
  if (
    typeof developmentValue === 'string' &&
    developmentValue.trim().length > 0
  ) {
    return developmentValue;
  }

  const runtimeValue = runtimeConfig?.[key];
  return typeof runtimeValue === 'string' ? runtimeValue : undefined;
};

const resolvedRuntimeConfig = (key: keyof RuntimeConfig): string | undefined =>
  resolveRuntimeConfigValue(
    key,
    window.__RUNTIME_CONFIG__,
    import.meta.env as RuntimeConfigSource,
    import.meta.env.DEV
  );

export const getRuntimeConfig = (key: keyof RuntimeConfig): string => {
  const runtimeConfig = resolvedRuntimeConfig(key);

  if (runtimeConfig === undefined) {
    if (!window.__RUNTIME_CONFIG__) {
      throw new Error('Runtime config not initialized');
    }
    throw new Error(`Runtime config key ${key} not found`);
  }

  return runtimeConfig;
};

export const getOptionalRuntimeConfig = (
  key: keyof RuntimeConfig
): string | undefined => resolvedRuntimeConfig(key);

export default getRuntimeConfig;
