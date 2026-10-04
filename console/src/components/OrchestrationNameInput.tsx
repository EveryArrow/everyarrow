import React, { useEffect } from 'react';
import { useGetStartedWithEveryArrowWizardStore } from './TemplatePages/everyarrow/Orchestrations/store';
import { Input } from './input';

const OrchestrationNameInput: React.FC = () => {
  const {
    orchestrationName,
    updateOrchestrationName,
    sourceServerName,
    targetServerName,
  } = useGetStartedWithEveryArrowWizardStore((state) => ({
    orchestrationName: state.orchestrationName,
    updateOrchestrationName: state.updateOrchestrationName,
    sourceServerName: state.sourceServerName,
    targetServerName: state.targetServerName,
  }));

  // Set default orchestration name if empty
  useEffect(() => {
    if (!orchestrationName && sourceServerName && targetServerName) {
      const defaultName = `${sourceServerName} to ${targetServerName} Orchestration`;
      updateOrchestrationName(defaultName);
    }
  }, [
    orchestrationName,
    sourceServerName,
    targetServerName,
    updateOrchestrationName,
  ]);

  return (
    <div className="form-group mb-4">
      <label className="form-label">Orchestration Name</label>
      <Input
        id="orchestration-name"
        placeholder="Enter orchestration name"
        value={orchestrationName}
        onChange={(e) => updateOrchestrationName(e.target.value)}
        className="w-full mt-2"
        autoFocus
      />
    </div>
  );
};

export default OrchestrationNameInput;
