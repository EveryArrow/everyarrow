import React, { useState } from 'react';
import { Button, Popup } from '../../../everyarrow-controls';
import ServerDetails from '../../../ServerDetails';
import Loader from '../../../Loader';
import { SupportedServer } from '../../../../models/everyarrow/SupportedServer';
import { toast } from 'sonner';
import { useEditConnectionStore } from './store';

interface EditConnectionProps {
  isOpen: boolean;
  close: () => void;
  handleSubmit: (
    selectedServer: SupportedServer | null,
    serverName: string | null,
    serverConnectionDetails: Record<string, string>
  ) => Promise<boolean>;
}

const EditConnection: React.FC<EditConnectionProps> = ({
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
  } = useEditConnectionStore();
  const [currentStep, setCurrentStep] = useState(0);
  const [isSaving, setIsSaving] = useState(false);
  const [steps] = useState(['Server Credentials']);

  const reset = () => {
    updateServerName(null);
    updateSupportedServer(null);
    updateServerConnectionDetails({});
    setCurrentStep(0);
  };

  const handleSubmitWrapper = async () => {
    setIsSaving(true);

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
      <p className="text-xl font-semibold text-gray-800">
        Edit Connection: {serverName}
      </p>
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
        <div className="flex-1 overflow-y-auto">
          {currentStep === 0 && (
            <ServerDetails
              serverConnectionDetails={serverConnectionDetails}
              serverName={serverName}
              supportedServer={supportedServer}
              updateServerConnectionDetails={updateServerConnectionDetails}
              updateServerName={updateServerName}
            />
          )}
        </div>

        {/* Navigation Buttons */}
        <div className="flex mt-auto justify-between px-6 py-4 border-t border-gray-200">
          <Button
            text="Previous"
            disabled={currentStep === 0 || isSaving}
            onClick={goToPreviousStep}
            className="h-11 w-36 bg-gray-700 text-white rounded-md hover:bg-gray-800"
          />
          <div className="flex gap-2 items-center">
            <Button
              text={currentStep === steps.length - 1 ? 'Finish' : 'Next'}
              onClick={
                currentStep === steps.length - 1
                  ? handleSubmitWrapper
                  : goToNextStep
              }
              className="h-11 w-36 bg-[#FF9935] text-white rounded-md hover:bg-[#A7DDE8]"
              disabled={
                isSaving || (currentStep === 0 && supportedServer == null)
              }
            />
            {isSaving && (
              <div className="flex justify-center items-center">
                <Loader />
              </div>
            )}
          </div>
        </div>
      </div>
    </Popup>
  );
};

export default React.memo(EditConnection);
