import { create } from 'zustand';
import { SupportedServer } from '../../../../../models/everyarrow/SupportedServer';
import { Resource } from '../../../../../models/everyarrow/Resource';

type PipelineAddWizardState = {
  sourceServerConnectionDetails: Record<string, string>;
  sourceSupportedServer: SupportedServer | null;
  sourceServerName: string | null;
  sourceServerOption: 'existing' | '';
  sourceServerId: number | null;
  usingExistingSourceServer: boolean;

  targetServerConnectionDetails: Record<string, string>;
  targetSupportedServer: SupportedServer | null;
  targetServerName: string | null;
  targetServerOption: 'existing' | '';
  targetServerId: number | null;
  usingExistingTargetServer: boolean;

  sourceServerTested: boolean;
  targetServerTested: boolean;

  sourceServerResources: Resource[];
  targetServerResources: Resource[];
};

type PipelineAddWizardActions = {
  updateSourceServerConnectionDetails: (
    connectionDetails:
      | Record<string, string>
      | ((prev: Record<string, string>) => Record<string, string>)
  ) => void;
  updateSourceSupportedServer: (
    supportedServer: SupportedServer | null
  ) => void;
  updateSourceServerName: (serverName: string | null) => void;
  updateSourceServerOption: (option: 'existing' | '') => void;
  updateSourceServerId: (id: number | null) => void;
  updateUsingExistingSourceServer: (value: boolean) => void;

  updateTargetServerConnectionDetails: (
    connectionDetails:
      | Record<string, string>
      | ((prev: Record<string, string>) => Record<string, string>)
  ) => void;
  updateTargetSupportedServer: (
    supportedServer: SupportedServer | null
  ) => void;
  updateTargetServerName: (serverName: string | null) => void;
  updateTargetServerOption: (option: 'existing' | '') => void;
  updateTargetServerId: (id: number | null) => void;
  updateUsingExistingTargetServer: (value: boolean) => void;

  updateSourceServerTested: (tested: boolean) => void;
  updateTargetServerTested: (tested: boolean) => void;

  updateSourceServerResources: (
    resources: Resource[] | ((prev: Resource[]) => Resource[])
  ) => void;
  updateTargetServerResources: (
    resources: Resource[] | ((prev: Resource[]) => Resource[])
  ) => void;

  reset: () => void;
};

const pipelineAddWizardStoreInitialState: PipelineAddWizardState = {
  sourceServerConnectionDetails: {},
  sourceSupportedServer: null,
  sourceServerName: null,
  sourceServerOption: '',
  sourceServerId: null,
  usingExistingSourceServer: false,

  targetServerConnectionDetails: {},
  targetSupportedServer: null,
  targetServerName: null,
  targetServerOption: '',
  targetServerId: null,
  usingExistingTargetServer: false,

  sourceServerTested: false,
  targetServerTested: false,

  sourceServerResources: [],
  targetServerResources: [],
};

export const usePipelineAddWizardStore = create<
  PipelineAddWizardState & PipelineAddWizardActions
>((set) => ({
  ...pipelineAddWizardStoreInitialState,

  updateSourceServerConnectionDetails: (connectionDetails) =>
    set((state) => ({
      sourceServerConnectionDetails:
        typeof connectionDetails === 'function'
          ? connectionDetails(state.sourceServerConnectionDetails)
          : connectionDetails,
    })),

  updateSourceSupportedServer: (supportedServer) =>
    set((state) =>
      state.sourceSupportedServer?.id === supportedServer?.id
        ? { sourceSupportedServer: supportedServer }
        : { sourceSupportedServer: supportedServer, sourceServerResources: [] }
    ),

  updateSourceServerName: (serverName) =>
    set(() => ({
      sourceServerName: serverName,
    })),

  updateSourceServerId: (id) =>
    set((state) =>
      state.sourceServerId === id
        ? { sourceServerId: id }
        : { sourceServerId: id, sourceServerResources: [] }
    ),

  updateSourceServerOption: (option) =>
    set(() => ({
      sourceServerOption: option,
    })),

  updateUsingExistingSourceServer: (value) =>
    set(() => ({
      usingExistingSourceServer: value,
    })),

  updateTargetServerOption: (option) =>
    set(() => ({
      targetServerOption: option,
    })),

  updateTargetServerId: (id) =>
    set((state) =>
      state.targetServerId === id
        ? { targetServerId: id }
        : { targetServerId: id, targetServerResources: [] }
    ),

  updateTargetServerConnectionDetails: (connectionDetails) =>
    set((state) => ({
      targetServerConnectionDetails:
        typeof connectionDetails === 'function'
          ? connectionDetails(state.targetServerConnectionDetails)
          : connectionDetails,
    })),

  updateTargetSupportedServer: (supportedServer) =>
    set((state) =>
      state.targetSupportedServer?.id === supportedServer?.id
        ? { targetSupportedServer: supportedServer }
        : { targetSupportedServer: supportedServer, targetServerResources: [] }
    ),

  updateTargetServerName: (serverName) =>
    set(() => ({
      targetServerName: serverName,
    })),

  updateUsingExistingTargetServer: (value) =>
    set(() => ({
      usingExistingTargetServer: value,
    })),

  updateSourceServerTested: (tested) =>
    set(() => ({ sourceServerTested: tested })),
  updateTargetServerTested: (tested) =>
    set(() => ({ targetServerTested: tested })),

  updateSourceServerResources: (resources) =>
    set((state) => ({
      sourceServerResources:
        typeof resources === 'function'
          ? resources(state.sourceServerResources)
          : resources,
    })),

  updateTargetServerResources: (resources) =>
    set((state) => ({
      targetServerResources:
        typeof resources === 'function'
          ? resources(state.targetServerResources)
          : resources,
    })),

  reset: () => set(pipelineAddWizardStoreInitialState),
}));
