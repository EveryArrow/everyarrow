import React, { useState } from 'react';
import { Button, Popup } from '../../../everyarrow-controls';
import SupportedServers from '../../../SupportedServers';
import ServerDetails from '../../../ServerDetails';
import { SupportedServer } from '../../../../models/everyarrow/SupportedServer';
import Stepper from '../../../Stepper';
import { toast } from 'sonner';
import { useAddConnectionStore } from './store';
import AddConnectionActions from './AddConnectionActions';

interface AddConnectionWizardProps {
  isOpen: boolean;
  close: () => void;
  handleSubmit: (
    selectedServer: SupportedServer | null,
    serverName: string,
    serverConnectionDetails: Record<string, string>
  ) => Promise<boolean>;
}

const AddConnectionWizard: React.FC<AddConnectionWizardProps> = ({
  isOpen,
  close,
  handleSubmit,
}) => {
  const {
    serverName,
    supportedServer,
    serverConnectionDetails,
    updateServerName,
    updateSupportedServer,
    updateServerConnectionDetails,
  } = useAddConnectionStore();
  const [currentStep, setCurrentStep] = useState(0);
  const [isSaving, setIsSaving] = useState(false);
  const [steps] = useState(['Pick Server', 'Server Credentials']);

  const reset = () => {
    updateServerName(null);
    updateSupportedServer(null);
    updateServerConnectionDetails({});
    setCurrentStep(0);
  };

  const handleSubmitWrapper = async () => {
    setIsSaving(true);

    if (serverName == null) {
      toast.error('Server name must be provided.');
      return;
    }

    const success = await handleSubmit(
      supportedServer,
      serverName,
      serverConnectionDetails
    );

    if (success) {
      reset();
    }

    setIsSaving(false);
  };

  const goToNextStep = () => {
    const nextStep = currentStep + 1;

    if (nextStep == 1 && supportedServer == null) {
      toast.error('Server must be selected.');
      return;
    }

    setCurrentStep(nextStep);
  };

  const goToPreviousStep = () => {
    const prevStep = currentStep - 1;

    // Ensure the new step is valid (not negative)
    setCurrentStep(Math.max(prevStep, 0));
  };

  const renderTitle = () => (
    <div className="flex items-center justify-between px-4 py-2">
      <img src="/images/logo.svg" alt="EveryArrow Logo" className="h-8" />
      <p className="text-xl font-semibold text-gray-800">Add Connection</p>
      <Button icon="close" onClick={close} className="text-gray-600" />
    </div>
  );

  return (
    <Popup
      visible={isOpen}
      onHiding={() => {
        close();
        reset();
      }}
      titleRender={renderTitle}
      height="95vh"
      width="90vw"
      showCloseButton={false}
      animation={{
        show: { type: 'fade', duration: 300 },
      }}
    >
      <div className="flex flex-col gap-6 h-full">
        {/* Stepper Section */}
        <Stepper
          steps={steps}
          currentStep={currentStep}
          // updateStep={(newVal) => setCurrentStep(newVal)}
        />

        <div className="flex-1 overflow-y-auto">
          {/* Current Step Component */}
          {currentStep === 0 && (
            <div className="px-10">
              <SupportedServers
                serverConnectionDetails={serverConnectionDetails}
                supportedServer={supportedServer}
                updateServerConnectionDetails={updateServerConnectionDetails}
                updateSupportedServer={updateSupportedServer}
              />
            </div>
          )}
          {currentStep === 1 && (
            <ServerDetails
              serverConnectionDetails={serverConnectionDetails}
              serverName={serverName}
              supportedServer={supportedServer}
              updateServerConnectionDetails={updateServerConnectionDetails}
              updateServerName={updateServerName}
              showTestConnection={false}
            />
          )}
        </div>

        <AddConnectionActions
          currentStep={currentStep}
          finalStep={steps.length - 1}
          isSaving={isSaving}
          serverName={serverName}
          supportedServer={supportedServer}
          serverConnectionDetails={serverConnectionDetails}
          onPrevious={goToPreviousStep}
          onNext={goToNextStep}
          onSubmit={handleSubmitWrapper}
        />
      </div>
    </Popup>
  );
};

export default React.memo(AddConnectionWizard);
