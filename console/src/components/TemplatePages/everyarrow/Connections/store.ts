import { create } from 'zustand';
import { SupportedServer } from '../../../../models/everyarrow/SupportedServer';

type ConnectionState = {
  serverConnectionDetails: Record<string, string>;
  supportedServer: SupportedServer | null;
  serverName: string | null;
};

type ConnectionActions = {
  updateServerConnectionDetails: (
    config:
      | Record<string, string>
      | ((prev: Record<string, string>) => Record<string, string>)
  ) => void;
  updateSupportedServer: (config: SupportedServer | null) => void;
  updateServerName: (server: string | null) => void;
};

export const useAddConnectionStore = create<
  ConnectionState & ConnectionActions
>((set) => ({
  serverConnectionDetails: {},
  supportedServer: null,
  serverName: null,

  updateServerConnectionDetails: (config) =>
    set((state) => ({
      serverConnectionDetails:
        typeof config === 'function'
          ? config(state.serverConnectionDetails)
          : config,
    })),

  updateSupportedServer: (config) =>
    set(() => ({
      supportedServer: config,
    })),

  updateServerName: (config) =>
    set(() => ({
      serverName: config,
    })),
}));

export const useEditConnectionStore = create<
  ConnectionState & ConnectionActions
>((set) => ({
  serverConnectionDetails: {},
  supportedServer: null,
  serverName: null,

  updateServerConnectionDetails: (config) =>
    set((state) => ({
      serverConnectionDetails:
        typeof config === 'function'
          ? config(state.serverConnectionDetails)
          : config,
    })),

  updateSupportedServer: (config) =>
    set(() => ({
      supportedServer: config,
    })),

  updateServerName: (config) =>
    set(() => ({
      serverName: config,
    })),
}));
