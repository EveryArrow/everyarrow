import { useEffect, useState } from 'react';
import useSWR from 'swr';
import { Button, DateBox, Popup, TextBox } from '../everyarrow-controls';
import { toast } from 'sonner';
import { sendEvent, sendQuery } from '../../hooks/useBackend';
import { FiRepeat, FiClock, FiCalendar } from 'react-icons/fi';
import Loader from '../Loader';
import {
  listDittoeRunnerProviders,
  selectInitialDittoeRunnerProvider,
} from '../../projects/projectDittoeService';
import type {
  DittoeRunnerProvider,
  DittoeRunnerProviderOption,
} from '../../projects/projectDittoeTypes';

interface ScheduleWizardTypes {
  visible: boolean;
  onClose: () => void;
  orchestrationId: string;
}

const ScheduleWizard = ({ visible, onClose, orchestrationId }: ScheduleWizardTypes) => {
  const [isSaving, setIsSaving] = useState<boolean>(false);
  const [startDate, setStartDate] = useState<Date | ''>(new Date());
  const [runnerProviders, setRunnerProviders] = useState<
    DittoeRunnerProviderOption[]
  >([]);
  const [runnerProvider, setRunnerProvider] =
    useState<DittoeRunnerProvider | null>(null);
  const [runnerProvidersLoading, setRunnerProvidersLoading] = useState(false);

  const {
    data: existingSchedule,
    isLoading,
    mutate,
  } = useSWR(
    orchestrationId
      ? [
          'get_pipeline_metadata_group_schedules',
          { id: orchestrationId },
        ]
      : null,
    ([type, params]) => sendQuery(null, { type, params }),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );

  useEffect(() => {
    if (!visible) return;
    setRunnerProvidersLoading(true);
    listDittoeRunnerProviders()
      .then((providers) => {
        setRunnerProviders(providers);
        setRunnerProvider(selectInitialDittoeRunnerProvider(providers));
      })
      .catch((error) => {
        setRunnerProviders([]);
        setRunnerProvider(null);
        toast.error(
          'Unable to load DITTOE runner providers: ' +
            (error instanceof Error ? error.message : 'An error occurred')
        );
      })
      .finally(() => setRunnerProvidersLoading(false));
  }, [visible]);

  useEffect(() => {
    const savedProvider = existingSchedule?.[0]?.runner_provider as
      | DittoeRunnerProvider
      | undefined;
    if (
      savedProvider &&
      runnerProviders.some((provider) => provider.provider === savedProvider)
    ) {
      setRunnerProvider(savedProvider);
    }
  }, [existingSchedule, runnerProviders]);

  const handleSave = () => {
    if (!orchestrationId) {
      toast.error('Please select an orchestration.');
      return;
    }
    if (!startDate) {
      toast.error('Please select a Start Time.');
      return;
    }
    if (!runnerProvider) {
      toast.error('Please select a runner provider.');
      return;
    }

    setIsSaving(true);
    const params = {
      pipelineMetadataGroupId: orchestrationId,
      frequency: 'DAILY',
      startAt: new Date(startDate).toISOString(),
      scheduleId: existingSchedule?.[0]?.id,
      runnerProvider,
    };
    sendEvent(
      null,
      {
        type: existingSchedule?.[0]
          ? 'update_pipeline_metadata_group_schedule'
          : 'schedule_pipeline_metadata_group',
        params,
      },
    )
      .then(() => {
        if (existingSchedule?.[0]) {
          toast.success('Orchestration Schedule Updated!');
        } else {
          toast.success('Orchestration Schedule Created!');
        }
        mutate();
        onClose();
      })
      .catch((error) =>
        toast.error('Unable to create. Error: ' + (error as Error).message, {
          duration: 3000,
        })
      )
      .finally(() => setIsSaving(false));
  };

  const renderTitle = () => (
    <div className="flex items-center justify-between px-4 py-2">
      <img src="/images/logo.svg" alt="EveryArrow Logo" className="h-8" />
      <p className="text-xl font-semibold text-gray-800">
        Schedule orchestration
      </p>
      <Button icon="close" onClick={onClose} className="text-gray-600" />
    </div>
  );

  return (
    <Popup
      visible={visible}
      onHiding={onClose}
      titleRender={renderTitle}
      height="auto"
      width="50vw"
      showCloseButton={false}
      animation={{
        show: { type: 'fade', duration: 300 },
      }}
    >
      <div className="flex-1 overflow-y-auto p-6">
        {/* Enhanced Existing Schedule UI */}
        <div className="border border-orange-400 bg-orange-50 p-6 rounded-lg shadow-md">
          {isLoading ? (
            <Loader />
          ) : existingSchedule && existingSchedule[0] ? (
            <div className="space-y-4">
              <div className="flex items-center gap-4">
                <FiRepeat className="text-gray-600 text-lg" />
                <p className="text-sm text-gray-700">
                  <strong>Frequency:</strong> {existingSchedule[0].frequency}
                </p>
              </div>
              <div className="flex items-center gap-4">
                <FiCalendar className="text-gray-600 text-lg" />
                <p className="text-sm text-gray-700">
                  <strong>Established At:</strong>{' '}
                  {new Date(existingSchedule[0].created_at).toLocaleString()}
                </p>
              </div>
              <div className="flex items-center gap-4">
                <FiClock className="text-gray-600 text-lg" />
                <p className="text-sm text-gray-700">
                  <strong>Start Time:</strong>{' '}
                  {new Date(
                    `${existingSchedule[0]?.start_at}Z`
                  ).toLocaleString()}
                </p>
              </div>
              {existingSchedule[0].runner_provider && (
                <div className="flex items-center gap-4">
                  <FiRepeat className="text-gray-600 text-lg" />
                  <p className="text-sm text-gray-700">
                    <strong>Runner provider:</strong>{' '}
                    {existingSchedule[0].runner_provider}
                  </p>
                </div>
              )}
            </div>
          ) : (
            <p className="text-sm text-gray-500 italic">
              No existing schedule found for this orchestration.
            </p>
          )}
        </div>

        {/* Repeat Interval and Start Time */}
        <div className="grid grid-cols-3 gap-6 mt-6">
          <div className="p-4 border rounded-lg shadow-md">
            <h3 className="text-lg font-medium text-gray-800 mb-4">
              Frequency
            </h3>
            <TextBox value="DAILY" className="w-full" disabled />
          </div>
          <div className="p-4 border rounded-lg shadow-md">
            <h3 className="text-lg font-medium text-gray-800 mb-4">
              Runner provider
            </h3>
            <select
              className="h-10 w-full rounded-md border border-gray-300 bg-white px-3"
              value={runnerProvider ?? ''}
              onChange={(event) =>
                setRunnerProvider(event.target.value as DittoeRunnerProvider)
              }
              disabled={runnerProvidersLoading || isSaving}
            >
              <option value="" disabled>
                {runnerProvidersLoading
                  ? 'Loading providers...'
                  : 'Select a provider'}
              </option>
              {runnerProviders.map((provider) => (
                <option key={provider.provider} value={provider.provider}>
                  {provider.provider}
                  {provider.default ? ' (default)' : ''}
                </option>
              ))}
            </select>
          </div>
          <div className="p-4 border rounded-lg shadow-md">
            <h3 className="text-lg font-medium text-gray-800 mb-4">
              Start Time
            </h3>
            <DateBox
              type="datetime"
              value={startDate}
              onValueChanged={(e) => setStartDate(e.value)}
              placeholder="Select Start Time"
              className="w-full"
            />
          </div>
        </div>
      </div>

      {/* Navigation Buttons */}
      <div className="flex mt-auto justify-between px-6 py-4 border-t border-gray-200">
        <Button
          text="Cancel"
          onClick={onClose}
          className="h-11 w-36 bg-gray-700 text-white rounded-md hover:bg-gray-800"
        />
        <div className="flex gap-2 items-center">
          <Button
            text={isSaving ? 'Saving...' : 'Save'}
            onClick={handleSave}
            className="h-11 w-36 bg-[#FF9935] text-white rounded-md hover:bg-[#A7DDE8]"
            disabled={isSaving || runnerProvidersLoading || !runnerProvider}
          />
          {isSaving && (
            <div className="flex justify-center items-center">
              <Loader />
            </div>
          )}
        </div>
      </div>
    </Popup>
  );
};

export default ScheduleWizard;
