// SocketManager.tsx
import { useEffect, useRef } from 'react';
import { useSocketStore } from '../store/socketStore';
import { useAuthProvider } from '../hooks/useAuthProvider';

const SocketManager = () => {
  const { connectSocket, disconnectSocket } = useSocketStore();
  const { getToken, isAuthenticated } = useAuthProvider();
  const getTokenRef = useRef(getToken);

  useEffect(() => {
    getTokenRef.current = getToken;
  }, [getToken]);

  useEffect(() => {
    if (!isAuthenticated) {
      disconnectSocket();
      return undefined;
    }

    connectSocket(() => getTokenRef.current());

    return () => {
      disconnectSocket();
    };
  }, [connectSocket, disconnectSocket, isAuthenticated]);

  return null;
};

export default SocketManager;
