import { Button } from '../../../../everyarrow-controls';
import type {
  DittoeRunnerProvider,
  DittoeRunnerProviderOption,
} from '../../../../../projects/projectDittoeTypes';

interface OrchestrationStartNowActionsProps {
  canStart: boolean;
  providers: DittoeRunnerProviderOption[];
  selectedProvider: DittoeRunnerProvider | null;
  providersLoading: boolean;
  isStarting: boolean;
  onProviderChange: (provider: DittoeRunnerProvider) => void;
  onClose: () => void;
  onStart: () => void;
}

export const startOrchestrationAndClose = async (
  start: () => Promise<unknown>,
  close: () => void
) => {
  await start();
  close();
};

export function OrchestrationStartNowActions({
  canStart,
  providers,
  selectedProvider,
  providersLoading,
  isStarting,
  onProviderChange,
  onClose,
  onStart,
}: OrchestrationStartNowActionsProps) {
  return (
    <>
      {canStart && (
        <label className="grid gap-1 text-sm font-medium text-gray-700">
          Runner provider
          <select
            aria-label="Runner provider"
            className="h-11 min-w-48 rounded-md border border-gray-300 bg-white px-3"
            value={selectedProvider ?? ''}
            onChange={(event) =>
              onProviderChange(event.target.value as DittoeRunnerProvider)
            }
            disabled={providersLoading || isStarting}
          >
            <option value="" disabled>
              {providersLoading ? 'Loading providers...' : 'Select a provider'}
            </option>
            {providers.map((provider) => (
              <option key={provider.provider} value={provider.provider}>
                {provider.provider}
                {provider.default ? ' (default)' : ''}
              </option>
            ))}
          </select>
        </label>
      )}
      <Button
        text="Close"
        onClick={onClose}
        stylingMode="outlined"
        className="h-11 w-36 rounded-md"
        disabled={isStarting}
      />
      {canStart && (
        <Button
          text={isStarting ? 'Starting...' : 'Start now'}
          onClick={onStart}
          className="h-11 w-36 bg-[#FF9935] text-white rounded-md hover:bg-[#A7DDE8]"
          disabled={isStarting || providersLoading || !selectedProvider}
        />
      )}
    </>
  );
}
