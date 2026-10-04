// src/hooks/useSocketEvents.ts
import { useEffect } from 'react';
import { useSocketStore } from '../store/socketStore';
import { SocketEvents } from '../enums/SocketEvents';

export function useSocketEvents(
  eventName: SocketEvents,
  // eslint-disable-next-line @typescript-eslint/no-explicit-any
  handler: (...args: any[]) => void,
  options?: { once?: boolean }
) {
  const { socket } = useSocketStore();

  useEffect(() => {
    if (!socket) return;

    if (options?.once) {
      socket.once(eventName, handler);
    } else {
      socket.on(eventName, handler);
    }

    return () => {
      socket.off(eventName, handler);
    };
  }, [socket, eventName, handler, options]);
}
