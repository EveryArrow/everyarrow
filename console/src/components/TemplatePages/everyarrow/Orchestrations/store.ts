import { create } from 'zustand';
import { SupportedServer } from '../../../../models/everyarrow/SupportedServer';
import { Resource } from '../../../../models/everyarrow/Resource';
import type { DittoeResourceMapping } from '../../../../dittoe/targetMapping';

type GetStartedWithEveryArrowWizardState = {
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

  resourceMappings: DittoeResourceMapping[];

  // Naming state
  orchestrationName: string;

  pipelinesOrchestrationOption: 'immediate' | 'schedule' | 'saveOnly';

  pipelinesScheduleDate: Date;
};

type GetStartedWithEveryArrowWizardActions = {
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

  updateResourceMappings: (
    mappings:
      | DittoeResourceMapping[]
      | ((prev: DittoeResourceMapping[]) => DittoeResourceMapping[])
  ) => void;

  // Naming update function
  updateOrchestrationName: (name: string) => void;

  updatePipelinesOrchestrationOption: (
    option: 'immediate' | 'schedule' | 'saveOnly'
  ) => void;

  updatePipelinesScheduleDate: (date: Date) => void;

  reset: () => void;
};

const getStartedWithEveryArrowWizardStoreInitialState: GetStartedWithEveryArrowWizardState =
  {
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

    resourceMappings: [],

    // Naming state
    orchestrationName: '',

    pipelinesOrchestrationOption: 'immediate',

    pipelinesScheduleDate: new Date(),
  };

export const useGetStartedWithEveryArrowWizardStore = create<
  GetStartedWithEveryArrowWizardState & GetStartedWithEveryArrowWizardActions
>((set) => ({
  ...getStartedWithEveryArrowWizardStoreInitialState,

  updateSourceServerConnectionDetails: (connectionDetails) =>
    set((state) => ({
      sourceServerConnectionDetails:
        typeof connectionDetails === 'function'
          ? connectionDetails(state.sourceServerConnectionDetails)
          : connectionDetails,
    })),

  updateSourceSupportedServer: (supportedServer) =>
    set((state) => {
      if (state.sourceSupportedServer?.id === supportedServer?.id) {
        return { sourceSupportedServer: supportedServer };
      }

      return {
        sourceSupportedServer: supportedServer,
        sourceServerResources: [],
        resourceMappings: [],
      };
    }),

  updateSourceServerName: (serverName) =>
    set(() => ({
      sourceServerName: serverName,
    })),

  updateSourceServerId: (id) =>
    set((state) =>
      state.sourceServerId === id
        ? { sourceServerId: id }
        : {
            sourceServerId: id,
            sourceServerResources: [],
            resourceMappings: [],
          }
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
        : {
            targetServerId: id,
            targetServerResources: [],
          }
    ),

  updateTargetServerConnectionDetails: (connectionDetails) =>
    set((state) => ({
      targetServerConnectionDetails:
        typeof connectionDetails === 'function'
          ? connectionDetails(state.targetServerConnectionDetails)
          : connectionDetails,
    })),

  updateTargetSupportedServer: (supportedServer) =>
    set((state) => {
      if (state.targetSupportedServer?.id === supportedServer?.id) {
        return { targetSupportedServer: supportedServer };
      }

      return {
        targetSupportedServer: supportedServer,
        targetServerResources: [],
      };
    }),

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

  updateResourceMappings: (mappings) =>
    set((state) => ({
      resourceMappings:
        typeof mappings === 'function'
          ? mappings(state.resourceMappings)
          : mappings,
    })),

  updatePipelinesOrchestrationOption: (option) =>
    set(() => ({
      pipelinesOrchestrationOption: option,
    })),

  updatePipelinesScheduleDate: (date) =>
    set(() => ({
      pipelinesScheduleDate: date,
    })),

  updateOrchestrationName: (name) =>
    set(() => ({
      orchestrationName: name,
    })),

  reset: () => set(getStartedWithEveryArrowWizardStoreInitialState),
}));
