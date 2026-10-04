import { create } from 'zustand';
import { PipelineMetadataGroup } from '../models/everyarrow/PipelineMetadataGroup';

interface OrchestrationState {
  selectedOrchestration: PipelineMetadataGroup | undefined;
  setSelectedOrchestration: (
    orchestration: PipelineMetadataGroup | undefined
  ) => void;
}

export const useOrchestrationStore = create<OrchestrationState>((set) => ({
  selectedOrchestration: undefined,
  setSelectedOrchestration: (orchestration) =>
    set({ selectedOrchestration: orchestration }),
}));

export function useOrchestration() {
  return useOrchestrationStore();
}
