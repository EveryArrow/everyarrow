/* eslint-disable @typescript-eslint/no-explicit-any */
import { useEffect, useState } from 'react';
import { useAuth0 } from '@auth0/auth0-react';
import { useAuth } from '../components/AuthProvider';
import { isLocalServiceProxyMode } from './requestAuthMode';
import {
  getOptionalRuntimeConfig,
  getRuntimeConfig,
} from '../config/runtimeConfig';

interface AuthProvider {
  isLoading: boolean;
  isAuthenticated: boolean;
  login: () => void;
  logout: () => void;
  getToken: () => Promise<string | null>;
  user?: any;
  error?: any;
}

const activeAuthProvider = 'keycloak';

export function useAuthProvider(
  provider: 'auth0' | 'keycloak' = activeAuthProvider
): AuthProvider {
  const [user, setUser] = useState<any>(null);
  const [error] = useState<any>(null);
  const { keycloak, isAuthenticated } = useAuth(); // Get the initialized Keycloak instance
  const auth0 = useAuth0(); // Get Auth0 instance
  const localServiceProxy = isLocalServiceProxyMode(
    getOptionalRuntimeConfig('VITE_CONSOLE_AUTH_MODE'),
    getRuntimeConfig('VITE_BACKEND_SERVICES_URI'),
    import.meta.env.DEV
  );

  useEffect(() => {
    if (provider === 'keycloak') {
      if (localServiceProxy) {
        setUser(null);
        return;
      }

      if (isAuthenticated) {
        setUser(keycloak.tokenParsed);
      } else {
        keycloak.login();
      }
    }

    return undefined;
  }, [provider, isAuthenticated, keycloak, localServiceProxy]);

  return provider === 'auth0'
    ? {
        isLoading: auth0.isLoading,
        isAuthenticated: auth0.isAuthenticated,
        login: () => auth0.loginWithRedirect(),
        logout: () => auth0.logout(),
        getToken: async () => auth0.getAccessTokenSilently(),
        user: auth0.user,
        error: auth0.error,
      }
    : {
        isLoading: false, // No separate loading state since it's managed in AuthProvider
        isAuthenticated,
        login: () => {
          if (!localServiceProxy) keycloak.login();
        },
        logout: () => {
          if (!localServiceProxy) keycloak.logout();
        },
        getToken: async () => {
          if (localServiceProxy) return null;

          if (keycloak) {
            try {
              await keycloak.updateToken(120); // Refresh if token expires in 120 sec
              return keycloak.token || null;
            } catch (error) {
              console.error('Failed to refresh token:', error);
              return null;
            }
          }
          return null;
        },
        user,
        error,
      };
}
