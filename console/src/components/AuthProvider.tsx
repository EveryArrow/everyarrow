import { createContext, useContext, useEffect, useRef, useState } from 'react';
import Loader from './Loader';
import Keycloak from 'keycloak-js';
import keycloak, { initKeycloak } from '../utils/keycloak-auth';
import {
  addAxiosInterceptor,
  removeAxiosInterceptor,
} from '../hooks/useBackend';
import { isLocalServiceProxyMode } from '../hooks/requestAuthMode';
import {
  getOptionalRuntimeConfig,
  getRuntimeConfig,
} from '../config/runtimeConfig';
import { useUserStore } from '../store/userStore';
import User from '../models/User';

interface AuthContextType {
  keycloak: Keycloak;
  isAuthenticated: boolean;
  isInterceptorReady: boolean;
}

const AuthContext = createContext<AuthContextType | null>(null);

export const AuthProvider = ({ children }: { children: React.ReactNode }) => {
  const [isAuthenticated, setIsAuthenticated] = useState(false);
  const [isInterceptorReady, setIsInterceptorReady] = useState(false);
  const [initialized, setInitialized] = useState(false);
  const isInitializedRef = useRef(false);
  const interceptorIdRef = useRef<number | null>(null);
  const updateUser = useUserStore((state) => state.updateUser);
  const localServiceProxy = isLocalServiceProxyMode(
    getOptionalRuntimeConfig('VITE_CONSOLE_AUTH_MODE'),
    getRuntimeConfig('VITE_BACKEND_SERVICES_URI'),
    import.meta.env.DEV
  );

  useEffect(() => {
    const initializeAuth = async () => {
      if (isInitializedRef.current) return;
      isInitializedRef.current = true;

      if (localServiceProxy) {
        setIsAuthenticated(true);
        setIsInterceptorReady(true);
        setInitialized(true);
        return;
      }

      try {
        // Ensure we're using the singleton instance
        const kc = initKeycloak();
        const authenticated = await kc.init({
          onLoad: 'login-required',
          checkLoginIframe: false,
          pkceMethod: 'S256',
        });
        setIsAuthenticated(authenticated);
      } catch (error) {
        console.error('Failed to initialize Keycloak', error);
      } finally {
        setInitialized(true);
      }
    };

    // Debug logging in development only
    if (import.meta.env.DEV) {
      console.log('Auth state:', { isAuthenticated, initialized });
    }

    initializeAuth();
  }, [localServiceProxy]);

  useEffect(() => {
    if (localServiceProxy) {
      setIsInterceptorReady(initialized);
      return;
    }

    if (!initialized || !isAuthenticated) {
      setIsInterceptorReady(false);
      if (interceptorIdRef.current !== null) {
        removeAxiosInterceptor(interceptorIdRef.current);
        interceptorIdRef.current = null;
      }
      return;
    }

    const getToken = async () => {
      try {
        await keycloak.updateToken(120);
        return keycloak.token || null;
      } catch (error) {
        console.error('Failed to refresh token:', error);
        return null;
      }
    };

    if (interceptorIdRef.current !== null) {
      removeAxiosInterceptor(interceptorIdRef.current);
    }

    let cancelled = false;

    const prepareInterceptor = async () => {
      try {
        const token = await getToken();
        if (!token) {
          throw new Error('Keycloak token unavailable after authentication');
        }

        if (cancelled) {
          return;
        }

        interceptorIdRef.current = addAxiosInterceptor(getToken);
        const tokenUser = (keycloak.tokenParsed ?? {}) as User;
        updateUser(tokenUser);

        // The shared session boundary resolves effective identity before Console queries.
        setIsInterceptorReady(true);
      } catch (error) {
        console.error(
          'Failed to prepare authenticated request interceptor:',
          error
        );
        if (!cancelled) {
          setIsInterceptorReady(false);
        }
      }
    };

    void prepareInterceptor();

    return () => {
      cancelled = true;
      setIsInterceptorReady(false);
      if (interceptorIdRef.current !== null) {
        removeAxiosInterceptor(interceptorIdRef.current);
        interceptorIdRef.current = null;
      }
    };
  }, [initialized, isAuthenticated, localServiceProxy, updateUser]);

  if (!initialized) return <Loader />;

  return (
    <AuthContext.Provider
      value={{ keycloak, isAuthenticated, isInterceptorReady }}
    >
      {children}
    </AuthContext.Provider>
  );
};

export const useAuth = () => {
  const context = useContext(AuthContext);
  if (!context) throw new Error('useAuth must be used within an AuthProvider');
  return context;
};
