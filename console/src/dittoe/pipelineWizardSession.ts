export interface PipelineWizardSessionReset {
  resetStore: () => void;
  resetCurrentStep: () => void;
  resetSaving: () => void;
  resetMappings: () => void;
  resetExistingGroups: () => void;
  resetCompletionRecovery: () => void;
  resetPreparation: () => void;
}

export const resetPipelineWizardSession = (
  reset: PipelineWizardSessionReset
) => {
  reset.resetStore();
  reset.resetCurrentStep();
  reset.resetSaving();
  reset.resetMappings();
  reset.resetExistingGroups();
  reset.resetCompletionRecovery();
  reset.resetPreparation();
};
