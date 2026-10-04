import { describe, expect, it, vi } from 'vitest';
import { resetPipelineWizardSession } from './pipelineWizardSession';

describe('pipeline wizard session lifecycle', () => {
  it('clears the completed setup and all draft state before reopen', () => {
    const session = {
      store: 'created',
      currentStep: 5,
      saving: true,
      mappings: ['mapping'],
      existingGroups: ['group'],
      completionRecovery: 'failed-load',
      preparation: 'SETUP',
    };
    const resetStore = vi.fn(() => {
      session.store = 'initial';
    });

    resetPipelineWizardSession({
      resetStore,
      resetCurrentStep: () => {
        session.currentStep = 0;
      },
      resetSaving: () => {
        session.saving = false;
      },
      resetMappings: () => {
        session.mappings = [];
      },
      resetExistingGroups: () => {
        session.existingGroups = [];
      },
      resetCompletionRecovery: () => {
        session.completionRecovery = '';
      },
      resetPreparation: () => {
        session.preparation = 'EDITING';
      },
    });

    expect(resetStore).toHaveBeenCalledOnce();
    expect(session).toEqual({
      store: 'initial',
      currentStep: 0,
      saving: false,
      mappings: [],
      existingGroups: [],
      completionRecovery: '',
      preparation: 'EDITING',
    });
  });
});
