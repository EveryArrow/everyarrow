import { Button } from '../../../everyarrow-controls';
import type { SupportedServer } from '../../../../models/everyarrow/SupportedServer';
import ConnectionTestButton from '../../../ConnectionTestButton';
import Loader from '../../../Loader';

interface AddConnectionActionsProps {
  currentStep: number;
  finalStep: number;
  isSaving: boolean;
  serverName: string | null;
  supportedServer: SupportedServer | null;
  serverConnectionDetails: Record<string, string>;
  onPrevious: () => void;
  onNext: () => void;
  onSubmit: () => void;
}

export default function AddConnectionActions({
  currentStep,
  finalStep,
  isSaving,
  serverName,
  supportedServer,
  serverConnectionDetails,
  onPrevious,
  onNext,
  onSubmit,
}: AddConnectionActionsProps) {
  const isFinalStep = currentStep === finalStep;

  return (
    <div className="mt-auto grid grid-cols-1 items-center gap-3 border-t border-gray-200 px-6 py-4 sm:grid-cols-[1fr_auto_1fr]">
      <div className="flex items-center justify-start">
        <Button
          text="Previous"
          disabled={currentStep === 0 || isSaving}
          onClick={onPrevious}
          className="h-11 w-36 rounded-md bg-gray-700 text-white hover:bg-gray-800"
        />
      </div>

      <div className="flex min-h-11 items-center justify-center">
        {isFinalStep && (
          <ConnectionTestButton
            serverName={serverName}
            supportedServer={supportedServer}
            serverConnectionDetails={serverConnectionDetails}
          />
        )}
      </div>

      <div className="flex items-center justify-end gap-2">
        <Button
          text={isFinalStep ? 'Finish' : 'Next'}
          onClick={isFinalStep ? onSubmit : onNext}
          className="h-11 w-36 rounded-md bg-[#FF9935] text-white hover:bg-[#A7DDE8]"
          disabled={isSaving || (currentStep === 0 && supportedServer == null)}
        />
        {isSaving && (
          <div className="flex items-center justify-center">
            <Loader />
          </div>
        )}
      </div>
    </div>
  );
}
