// socketStore.ts
import { create } from 'zustand';
import { mayUseRealtime } from '../services/impersonationTransport';
import { io, Socket } from 'socket.io-client';
import { getRuntimeConfig } from '../config/runtimeConfig';

interface QueuedMessage {
  event: string;
  args: unknown[];
  timestamp: number;
}

type TokenProvider = () => Promise<string | null>;

interface SocketState {
  socket: Socket | null;
  authenticated: boolean;
  messageQueue: QueuedMessage[];
  connectSocket: (getToken: TokenProvider) => void;
  disconnectSocket: () => void;
  setAuthenticated: (value: boolean) => void;
  safeEmit: (event: string, ...args: unknown[]) => void;
  clearMessageQueue: () => void;
}

const MAX_QUEUED_MESSAGES = 100;
const MAX_QUEUE_AGE_MS = 60_000;
const MAX_EVENT_BYTES = 64 * 1024;

const serializedPayloadBytes = (args: unknown[]): number | null => {
  try {
    const serialized = JSON.stringify(args);
    return new TextEncoder().encode(serialized ?? 'null').length;
  } catch (error) {
    console.error('Realtime event payload is not serializable', error);
    return null;
  }
};

const debug = (...args: unknown[]) => {
  if (getRuntimeConfig('VITE_ENABLE_DEBUG') === 'true') {
    console.log('[SocketStore]', ...args);
  }
};

const isLoopbackHost = (hostname: string) =>
  hostname === 'localhost' || hostname === '127.0.0.1';

const resolveSocketConfig = () => {
  const configuredSocketUri = getRuntimeConfig('VITE_SOCKET_URI');
  const configuredSocketPath = getRuntimeConfig('VITE_SOCKET_SERVER_PATH');
  const backendUri = getRuntimeConfig('VITE_BACKEND_SERVICES_URI');

  try {
    const parsedSocketUri = new URL(
      configuredSocketUri,
      window.location.origin
    );
    const parsedBackendUri = new URL(backendUri, window.location.origin);

    const socketUsesLocalDevHost =
      isLoopbackHost(parsedSocketUri.hostname) &&
      parsedSocketUri.port === window.location.port;
    const backendIsRemote = !isLoopbackHost(parsedBackendUri.hostname);

    if (socketUsesLocalDevHost && backendIsRemote) {
      const socketPath =
        configuredSocketPath === '/ws/' ? '/socket.io/' : configuredSocketPath;

      return {
        uri: parsedBackendUri.origin,
        path: socketPath,
      };
    }
  } catch (error) {
    console.error('Failed to resolve socket URI from runtime config', error);
  }

  return {
    uri: configuredSocketUri,
    path: configuredSocketPath,
  };
};

export const useSocketStore = create<SocketState>((set, get) => ({
  socket: null,
  authenticated: false,
  messageQueue: [],

  connectSocket: (getToken) => {
    if (!mayUseRealtime()) return;
    const existing = get().socket;
    if (existing) {
      return;
    }
    const { uri, path } = resolveSocketConfig();
    debug('Connecting socket...');
    const socket = io(uri, {
      path,
      transports: ['websocket'],
      reconnectionAttempts: 5,
      reconnectionDelay: 1000,
      autoConnect: false,
      auth: (callback) => {
        getToken()
          .then((token) => callback(token ? { token } : {}))
          .catch((error: unknown) => {
            console.error(
              'Unable to obtain realtime authentication token',
              error
            );
            callback({});
          });
      },
    });

    socket.on('connect', () => {
      debug('Socket connected');
      set({ socket, authenticated: false });
    });

    socket.on('disconnect', (reason) => {
      debug('Socket disconnected:', reason);
      set({ authenticated: false });
    });

    socket.on('connect_error', (error) => {
      debug('Socket connection error:', error.message);
      set({ authenticated: false });
    });

    socket.on('authentication', (response: unknown) => {
      try {
        const parsed =
          typeof response === 'string' ? JSON.parse(response) : response;
        const status =
          parsed && typeof parsed === 'object' && 'status' in parsed
            ? (parsed as { status?: unknown }).status
            : null;
        get().setAuthenticated(status === 'success');
        if (status !== 'success') {
          socket.disconnect();
        }
      } catch (error) {
        console.error('Invalid realtime authentication response', error);
        get().setAuthenticated(false);
        socket.disconnect();
      }
    });

    set({ socket });
    socket.connect();
  },

  disconnectSocket: () => {
    const { socket } = get();
    debug('Disconnecting socket...');
    if (socket) {
      socket.disconnect();
    }
    set({ socket: null, authenticated: false, messageQueue: [] });
  },

  setAuthenticated: (value: boolean) => {
    const { socket, messageQueue } = get();
    debug(`Setting authenticated: ${value}`, {
      queueSize: messageQueue.length,
    });

    if (value && socket) {
      // If we're being authenticated, process any queued messages
      debug(`Processing ${messageQueue.length} queued messages`);
      const now = Date.now();
      messageQueue
        .filter(({ timestamp }) => now - timestamp <= MAX_QUEUE_AGE_MS)
        .forEach(({ event, args, timestamp }, index) => {
          const age = Date.now() - timestamp;
          debug(`Sending queued message ${index + 1}/${messageQueue.length}:`, {
            event,
            age: `${age}ms`,
            argCount: args.length,
          });
          try {
            socket.emit(event, ...args);
          } catch (error) {
            console.error('Error sending queued message:', error);
          }
        });
      set({ authenticated: value, messageQueue: [] });
    } else {
      set({ authenticated: value });
    }
  },

  safeEmit: (event: string, ...args: unknown[]) => {
    if (!mayUseRealtime())
      throw new Error(
        'Realtime operations are unavailable during impersonation or an identity transition.'
      );
    const { socket, authenticated, messageQueue } = get();
    const logContext = {
      event,
      argCount: args.length,
    };
    const payloadBytes = serializedPayloadBytes(args);
    if (payloadBytes === null) {
      return;
    }
    if (payloadBytes > MAX_EVENT_BYTES) {
      console.error(
        'Realtime event payload exceeds the 64KB limit',
        logContext
      );
      return;
    }

    if (!socket) {
      const error = 'Socket not initialized';
      console.error(error, logContext);
      return;
    }

    if (authenticated) {
      // If authenticated, emit immediately
      debug('Emitting message (authenticated):', logContext);
      try {
        socket.emit(event, ...args);
      } catch (error) {
        console.error('Error emitting message:', error, logContext);
      }
    } else {
      const newMessage = { event, args, timestamp: Date.now() };
      debug('Queueing message (not authenticated):', {
        ...logContext,
        queueSize: messageQueue.length + 1,
      });
      set((state) => ({
        messageQueue: [...state.messageQueue, newMessage]
          .filter(({ timestamp }) => Date.now() - timestamp <= MAX_QUEUE_AGE_MS)
          .slice(-MAX_QUEUED_MESSAGES),
      }));
    }
  },

  clearMessageQueue: () => {
    debug('Clearing message queue');
    set({ messageQueue: [] });
  },
}));
