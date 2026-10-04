import { Database, BarChart2, Lock, Loader2 } from 'lucide-react';
import DittoeEmptyState from '../../../DittoeEmptyState';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogDescription,
  DialogFooter,
} from '../../../../components/dialog';
import {
  Tooltip,
  TooltipContent,
  TooltipProvider,
  TooltipTrigger,
} from '../../../tooltip';
import { useOrchestration } from '../../../../store/orchestrationStore';
import { cn } from '../../../../utils';
import { NavLink } from 'react-router-dom';
import { useMemo, useCallback, useEffect } from 'react';
import { Button } from '../../../../components/button';

import OrchestrationManager from './OrchestrationManager';
import PipelineGraph from './PipelineGraph';
import PipelineLogs from './PipelineLogs';
import { useSearchParams } from 'react-router-dom';
import GetStartedWithEveryArrowWizard from './OrchestrationManager/GetStartedWithEveryArrowWizard';
import { useGetStartedWithEveryArrowWizardStore } from './store';
import ScheduleWizard from '../../../ScheduleWizard';
import { emitCustomEvent, useCustomEventListener } from 'react-custom-events';
import { useState } from 'react';
import { sendEvent } from '../../../../hooks/useBackend';
import { toast } from 'sonner';
import useOrchestrations from '../../../../hooks/useOrchestrations';
import {
  listDittoeRunnerProviders,
  selectInitialDittoeRunnerProvider,
} from '../../../../projects/projectDittoeService';
import type {
  DittoeRunnerProvider,
  DittoeRunnerProviderOption,
} from '../../../../projects/projectDittoeTypes';
import { useActiveProjectId } from '../../../../projects/useActiveProjectId';
import { resolveDittoeProjectId } from '../../../../dittoe/projectContext';

interface OrchestrationsProps {
  embedded?: boolean;
  forcedView?: string;
  projectId?: string | undefined;
}

export default function Navigation({
  embedded = false,
  forcedView,
  projectId: providedProjectId,
}: OrchestrationsProps) {
  const activeProjectId = useActiveProjectId();
  const projectId = resolveDittoeProjectId(providedProjectId, activeProjectId);
  const [searchParams, setSearchParams] = useSearchParams();
  const { selectedOrchestration, setSelectedOrchestration } =
    useOrchestration();

  const orchestrationId = searchParams.get('orchestration_id') ?? '';
  const view = (forcedView ?? searchParams.get('view') ?? 'orchestration').toLowerCase();
  const {
    data: orchestrations,
    isLoading: orchestrationsLoading,
    mutate: mutateOrchestrations,
  } = useOrchestrations('names_only');

  // Synchronize URL parameter with store when orchestrationId changes or when orchestrations data loads
  useEffect(() => {
    if (orchestrationId && orchestrations?.length) {
      const selectedGroup = orchestrations.find(
        (group) => group.id === orchestrationId
      );
      if (
        selectedGroup &&
        (!selectedOrchestration || selectedOrchestration.id !== orchestrationId)
      ) {
        setSelectedOrchestration(selectedGroup);
      }
    } else if (!orchestrationId && selectedOrchestration) {
      setSelectedOrchestration(undefined);
    }
  }, [
    orchestrationId,
    orchestrations,
    selectedOrchestration,
    setSelectedOrchestration,
  ]);
  const [isDeleteDialogOpen, setIsDeleteDialogOpen] = useState(false);
  const [isStartDialogOpen, setIsStartDialogOpen] = useState(false);
  const [isStarting, setIsStarting] = useState(false);
  const [runnerProviders, setRunnerProviders] = useState<
    DittoeRunnerProviderOption[]
  >([]);
  const [selectedRunnerProvider, setSelectedRunnerProvider] =
    useState<DittoeRunnerProvider | null>(null);
  const [runnerProvidersLoading, setRunnerProvidersLoading] = useState(false);

  useEffect(() => {
    if (!isStartDialogOpen) return;
    setRunnerProvidersLoading(true);
    listDittoeRunnerProviders()
      .then((providers) => {
        setRunnerProviders(providers);
        setSelectedRunnerProvider(selectInitialDittoeRunnerProvider(providers));
      })
      .catch((error) => {
        setRunnerProviders([]);
        setSelectedRunnerProvider(null);
        toast.error(
          'Unable to load DITTOE runner providers: ' +
            (error instanceof Error ? error.message : 'An error occurred')
        );
      })
      .finally(() => setRunnerProvidersLoading(false));
  }, [isStartDialogOpen]);

  const [addOrchestrationWizardVisible, setAddOrchestrationWizardVisible] =
    useState<boolean>(false);

  const resetGetStartedWithEveryArrowWizardStore =
    useGetStartedWithEveryArrowWizardStore.getState().reset;

  const isGetStartedWithEveryArrowWizardOpen =
    searchParams.get('get_started_with_everyarrow_wizard_open') === 'true';

  const closeGetStartedWithEveryArrowWizard = () => {
    resetGetStartedWithEveryArrowWizardStore();
    const newSearchParams = new URLSearchParams(searchParams);
    newSearchParams.delete('get_started_with_everyarrow_wizard_open');
    setSearchParams(newSearchParams);
  };


  const closeAddOrchestrationWizard = () => {
    setAddOrchestrationWizardVisible(false);
  };

  const [scheduleWizardVisible, setScheduleWizardVisible] =
    useState<boolean>(false);

  function closeScheduleWizard() {
    setScheduleWizardVisible(false);
  }

  useCustomEventListener('onOrchestrationScheduleButtonClick', () => {
    setScheduleWizardVisible(true);
  });

  useCustomEventListener('onOrchestrationNewButtonClick', () => {
    setAddOrchestrationWizardVisible(true);
  });

  useCustomEventListener('onOrchestrationDeleteButtonClick', () => {
    if (!orchestrationId) {
      toast.error('No orchestration selected');
      return;
    }

    setIsDeleteDialogOpen(true);
  });

  useCustomEventListener('onOrchestrationStartButtonClick', () => {
    if (!orchestrationId) {
      toast.error('No orchestration selected');
      return;
    }

    setIsStartDialogOpen(true);
  });

  // Listen for orchestration mutations from the wizard
  useCustomEventListener(
    'mutateUsePipelineMetadataGroupsInPipelineGroupSelectBox',
    () => {
      mutateOrchestrations();
    }
  );

  const handleStartOrchestration = () => {
    if (!selectedRunnerProvider) {
      toast.error('Select an available runner provider.');
      return;
    }
    setIsStartDialogOpen(false);
    setIsStarting(true);
    toast.info('Starting orchestration...');

    sendEvent(null, {
      type: 'start_pipeline_metadata_group',
      params: {
        pipelineMetadataGroupId: orchestrationId,
        runner_provider: selectedRunnerProvider,
      },
    })
      .then(() => {
        toast.success('Orchestration started successfully');
      })
      .catch((error) => {
        toast.error(
          'Failed to start orchestration: ' +
            (error instanceof Error ? error.message : 'An error occurred')
        );
      })
      .finally(() => {
        setIsStarting(false);
      });
  };

  const handleDeleteOrchestration = () => {
    setIsDeleteDialogOpen(false);
    toast.info('Deleting orchestration...');

    sendEvent(null, {
      type: 'delete_orchestration',
      params: {
        id: orchestrationId,
      },
    })
      .then(() => {
        toast.success('Orchestration deleted successfully');
        emitCustomEvent(
          'mutateUsePipelineMetadataGroupsInPipelineGroupSelectBox'
        );
        setSearchParams((searchParams) => {
          const newSearchParams = new URLSearchParams(searchParams);
          newSearchParams.delete('orchestration_id');
          return newSearchParams;
        });
        setSelectedOrchestration(undefined);
      })
      .catch((error) => {
        toast.error(
          'Failed to delete orchestration: ' +
            (error instanceof Error ? error.message : 'An error occurred')
        );
      });
  };

  /**
   * Build `to` URLs so that ONLY `orchestration_id` (if present)
   * survives when switching between tabs.
   */
  const buildTo = useCallback(
    (nextView: string) => {
      const params = new URLSearchParams();
      params.set('view', nextView);
      if (orchestrationId) params.set('orchestration_id', orchestrationId);
      if (embedded) {
        params.delete('view');
        params.set(
          'workspace_tab',
          nextView === 'pipeline-logs' ? 'runs' : nextView
        );
        return `/pipelines?${params.toString()}`;
      }

      return `/orchestrations?${params.toString()}`;
    },
    [embedded, orchestrationId]
  );

  /* ------------------------------------------------------------------
   * Sync orchestration store with URL ------------------------------- */
  useEffect(() => {
    if (orchestrationsLoading) return;
    if (orchestrationId) {
      const found = orchestrations?.find((o) => o.id === orchestrationId);

      if (found) {
        setSelectedOrchestration(found);
      }
    }
  }, [
    orchestrationId,
    orchestrationsLoading,
    orchestrations,
    setSelectedOrchestration,
  ]);

  /* ------------------------------------------------------------------
   * Tab definitions ------------------------------------------------- */
  const tabs = useMemo(
    () => [
      {
        name: 'Orchestration',
        to: buildTo('orchestration'),
        icon: <Database className="h-4 w-4 mr-2" />,
        isActive: () => view === 'orchestration',
        disabled: false,
      },
      {
        name: 'Pipeline Graph',
        to: buildTo('pipeline-graph'),
        icon: <BarChart2 className="h-4 w-4 mr-2" />,
        isActive: () => view === 'pipeline-graph',
        disabled: !selectedOrchestration,
      },
      {
        name: 'Runs',
        to: buildTo('pipeline-logs'),
        icon: <BarChart2 className="h-4 w-4 mr-2" />,
        isActive: () => view === 'pipeline-logs',
        disabled: !selectedOrchestration,
      },
    ],
    [buildTo, view, selectedOrchestration]
  );

  const getMainContent = () => {
    if (orchestrationsLoading) return <p role="status" className="p-8">Loading orchestrations…</p>;
    if (!selectedOrchestration) {
      return (
        <DittoeEmptyState onCreate={() => setAddOrchestrationWizardVisible(true)} />
      );
    }

    if (orchestrationsLoading) {
      return (
        <div className="flex items-center justify-center h-full">
          <div className="flex flex-col items-center space-y-4">
            <Loader2 className="h-12 w-12 animate-spin text-[#FF9935]" />
            <p className="text-lg font-medium text-gray-700">
              Loading orchestrations...
            </p>
          </div>
        </div>
      );
    }

    if (orchestrations?.length == 0) {
      return (
        <div className="flex items-center justify-center h-full">
          <div className="flex flex-col items-center space-y-4">
            <p className="text-lg font-medium text-gray-700 mt-10">
              Please select or create an orchestration
            </p>
          </div>
        </div>
      );
    }

    if (!selectedOrchestration) {
      return (
        <div className="flex items-center justify-center h-full">
          <div className="flex flex-col items-center space-y-4">
            <Loader2 className="h-12 w-12 animate-spin text-[#FF9935]" />
            <p className="text-lg font-medium text-gray-700">
              Loading orchestration...
            </p>
          </div>
        </div>
      );
    }

    return (
      <>
        {view === 'orchestration' && <OrchestrationManager />}
        {view === 'pipeline-graph' && <PipelineGraph />}
        {view === 'pipeline-logs' && <PipelineLogs />}
      </>
    );
  };

  /* ------------------------------------------------------------------
   * Render ----------------------------------------------------------- */
  return (
    <>
      {!embedded && (
        <div className="border-b border-slate-200 mt-4">
          <nav className="flex -mb-px">
            <TooltipProvider>
              {tabs.map((tab) => {
                const active = tab.isActive();

                return (
                  <Tooltip key={tab.to} delayDuration={300}>
                    <TooltipTrigger asChild>
                      <div className="relative">
                        {tab.disabled ? (
                          <div
                            className={cn(
                              'flex items-center px-6 py-3 text-sm font-medium transition-colors border-b-2 whitespace-nowrap',
                              'border-transparent text-slate-400 cursor-not-allowed'
                            )}
                          >
                            {tab.icon}
                            {tab.name}
                            <Lock className="h-3 w-3 ml-1 text-slate-400" />
                          </div>
                        ) : (
                          <NavLink
                            to={tab.to}
                            className={cn(
                              'flex items-center px-6 py-3 text-sm font-medium transition-colors border-b-2 whitespace-nowrap',
                              active
                                ? 'border-orange-500 text-orange-600'
                                : 'border-transparent text-slate-500 hover:text-slate-700 hover:border-slate-300'
                            )}
                            end={tab.to === '/'}
                          >
                            {tab.icon}
                            {tab.name}
                          </NavLink>
                        )}
                      </div>
                    </TooltipTrigger>
                    {tab.disabled && (
                      <TooltipContent side="bottom">
                        <p>Select an orchestration first</p>
                      </TooltipContent>
                    )}
                  </Tooltip>
                );
              })}
            </TooltipProvider>
          </nav>
        </div>
      )}

      <div className="flex-1 overflow-hidden bg-white text-gray-900 [color-scheme:light]">{getMainContent()}</div>

      {selectedOrchestration && (
        <ScheduleWizard
          orchestrationId={selectedOrchestration.id}
          visible={scheduleWizardVisible}
          onClose={closeScheduleWizard}
        />
      )}

      <GetStartedWithEveryArrowWizard
        isOpen={addOrchestrationWizardVisible}
        onClose={closeAddOrchestrationWizard}
        title="Add Orchestration"
        projectId={projectId ?? undefined}
      />

      <GetStartedWithEveryArrowWizard
        isOpen={isGetStartedWithEveryArrowWizardOpen}
        onClose={closeGetStartedWithEveryArrowWizard}
        projectId={projectId ?? undefined}
      />

      <Dialog open={isDeleteDialogOpen} onOpenChange={setIsDeleteDialogOpen}>
        <DialogContent className="bg-white">
          <DialogHeader>
            <DialogTitle>Confirm Deletion</DialogTitle>
            <DialogDescription>
              Are you sure you want to delete the orchestration
              {selectedOrchestration?.name}? This action cannot be undone.
            </DialogDescription>
          </DialogHeader>
          <DialogFooter>
            <Button
              variant="outline"
              onClick={() => setIsDeleteDialogOpen(false)}
            >
              Cancel
            </Button>
            <Button variant="destructive" onClick={handleDeleteOrchestration}>
              Delete
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <Dialog open={isStartDialogOpen} onOpenChange={setIsStartDialogOpen}>
        <DialogContent className="bg-white">
          <DialogHeader>
            <DialogTitle>Confirm Start</DialogTitle>
            <DialogDescription>
              Are you sure you want to start the orchestration
              {selectedOrchestration?.name}?
            </DialogDescription>
          </DialogHeader>
          <label className="grid gap-2 text-sm font-medium text-gray-700">
            Runner provider
            <select
              className="h-10 rounded-md border border-gray-300 bg-white px-3"
              value={selectedRunnerProvider ?? ''}
              onChange={(event) =>
                setSelectedRunnerProvider(
                  event.target.value as DittoeRunnerProvider
                )
              }
              disabled={runnerProvidersLoading || isStarting}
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
          </label>
          <DialogFooter>
            <Button
              variant="outline"
              onClick={() => setIsStartDialogOpen(false)}
              disabled={isStarting}
            >
              Cancel
            </Button>
            <Button
              variant="default"
              onClick={handleStartOrchestration}
              disabled={isStarting || runnerProvidersLoading || !selectedRunnerProvider}
            >
              {isStarting ? (
                <>
                  <Loader2 className="mr-2 h-4 w-4 animate-spin" />
                  Starting...
                </>
              ) : (
                'Start Orchestration'
              )}
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>
    </>
  );
}
