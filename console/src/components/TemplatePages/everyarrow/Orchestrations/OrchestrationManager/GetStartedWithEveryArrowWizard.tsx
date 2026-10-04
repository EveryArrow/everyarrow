import { prepareWizardMappings } from '../../../../../dittoe/prepareWizardMappings';
import ProjectContextLabel from '../../../../ProjectContextLabel';
import { useWarnBeforeLeaving } from '../../../../../projects/useWarnBeforeLeaving';
import React, { useEffect, useLayoutEffect, useMemo, useReducer, useRef, useState } from 'react';
import { Button, Popup } from '../../../../everyarrow-controls';
import { toast } from 'sonner';
import { useSearchParams } from 'react-router-dom';
import ServerResources from '../../../../ServerResources';
import Loader from '../../../../Loader';
import { useGetStartedWithEveryArrowWizardStore } from '../store';
import Stepper from '../../../../Stepper';
import ServerDetails from '../../../../ServerDetails';
import useSupportedServers from '../../../../../hooks/useSupportedServers';
import { SupportedServer } from '../../../../../models/everyarrow/SupportedServer';
import SelectServer from '../../../../SelectServer';
import SetupOrchestrationProgress from '../../../../SetupOrchestrationProgress';
import { createCustomerServer, getDefaultPerchEnvironment } from '../../utils';
import { emitCustomEvent } from 'react-custom-events';
import useOrchestrations from '../../../../../hooks/useOrchestrations';
import { useOrchestration } from '../../../../../store/orchestrationStore';
import ServerContext from './ServerContext';
import { useSWRConfig } from 'swr';
import {
  createOperationCorrelationId,
  reportClientOperationFailure,
} from '../../../../../services/clientOperationFailure';
import {
  listDittoeRunnerProviders,
  selectInitialDittoeRunnerProvider,
  startDittoeOrchestration,
} from '../../../../../projects/projectDittoeService';
import type {
  DittoeRunnerProvider,
  DittoeRunnerProviderOption,
} from '../../../../../projects/projectDittoeTypes';
import {
  OrchestrationStartNowActions,
  startOrchestrationAndClose,
} from './OrchestrationStartNowActions';
import { validateOrchestrationEndpointSelection } from './orchestrationEndpointIdentity';
import { DITTOE_PROJECT_CONTEXT_MESSAGE } from '../../../../../dittoe/projectContext';
import DittoeResourceMapping from '../../../../DittoeResourceMapping';
import DittoeWizardReview from '../../../../DittoeWizardReview';
import DittoeReviewFeedback from '../../../../DittoeReviewFeedback';
import { useWizardFieldLoader, useDittoeResourceDiscovery } from '../../../../../hooks/useDittoeResourceDiscovery';
import {
  buildDittoeWizardDraft,
  validateDittoeResourceMappings,
} from '../../../../../dittoe/targetMapping';
import {
  dittoeWizardPreparationReducer,
  initialDittoeWizardPreparationState,
  readPendingWizardSave,
  clearPendingWizardSave,
  submitDittoeWizardDraft,
} from '../../../../../dittoe/wizardDraftService';
import { createAndActivateWizardConnection } from '../../../../../dittoe/wizardConnectionActivation';

interface Step {
  label: string;
  component: JSX.Element;
  validate?: () => boolean;
  onNext?: () => Promise<boolean> | boolean;
}

const GetStartedWithEveryArrowWizard = ({
  isOpen,
  onClose,
  title,
  projectId,
  onCreated,
}: {
  isOpen: boolean;
  onClose: () => void;
  title?: string;
  projectId?: string | undefined;
  onCreated?: (orchestrationId: string) => void;
}) => {
  const loadFields = useWizardFieldLoader(isOpen);
  const { data: supportedServers } = useSupportedServers();
  const { mutate: mutateOrchestrations } = useOrchestrations(
    'names_only',
    projectId
  );
  const { setSelectedOrchestration } = useOrchestration();
  const { mutate: mutateCache } = useSWRConfig();

  const {
    // Source server
    sourceSupportedServer,
    sourceServerConnectionDetails,
    sourceServerName,
    sourceServerResources,
    sourceServerId,
    usingExistingSourceServer,
    sourceServerTested,
    updateSourceSupportedServer,
    updateSourceServerConnectionDetails,
    updateSourceServerName,
    updateSourceServerId,
    updateUsingExistingSourceServer,
    updateSourceServerTested,
    updateSourceServerResources,
    // Target server
    targetSupportedServer,
    targetServerConnectionDetails,
    targetServerName,
    targetServerId,
    usingExistingTargetServer,
    targetServerTested,
    updateTargetSupportedServer,
    updateTargetServerConnectionDetails,
    updateTargetServerName,
    updateTargetServerId,
    updateUsingExistingTargetServer,
    updateTargetServerTested,
    // Resource mappings
    orchestrationName,
    resourceMappings,
    updateResourceMappings,
    updateOrchestrationName,
    // Reset function
    reset,
  } = useGetStartedWithEveryArrowWizardStore((state) => state);

  const [searchParams, setSearchParams] = useSearchParams();
  const [currentStep, setCurrentStep] = useState(0);
  const stepContentRef = useRef<HTMLDivElement>(null);
  const [isSaving, setIsSaving] = useState(false);
  const [mappingProgress, setMappingProgress] = useState('');
  const [mappingPercentage, setMappingPercentage] = useState<number | undefined>();
  const reviewAbort = useRef<AbortController | null>(null);
  useEffect(() => {
    if (!isOpen) reviewAbort.current?.abort();
    return () => reviewAbort.current?.abort();
  }, [isOpen]);
  const [pendingSave, setPendingSave] = useState<string | null>(() => readPendingWizardSave(projectId));
  useEffect(() => {
    if (isOpen) setPendingSave(readPendingWizardSave(projectId));
  }, [isOpen, projectId]);
  const [isSetupComplete, setIsSetupComplete] = useState(false);
  useWarnBeforeLeaving(isOpen && !isSetupComplete);
  const [preparation, dispatchPreparation] = useReducer(
    dittoeWizardPreparationReducer,
    initialDittoeWizardPreparationState
  );
  const {
    data: targetDiscovery,
    error: targetDiscoveryError,
    isLoading: targetDiscoveryLoading,
    progress: targetDiscoveryProgress,
  } = useDittoeResourceDiscovery(isOpen ? projectId : undefined, targetServerId, 'TARGET', true);
  const [createdOrchestrationId, setCreatedOrchestrationId] = useState<
    string | null
  >(null);
  const [runnerProviders, setRunnerProviders] = useState<
    DittoeRunnerProviderOption[]
  >([]);
  const [selectedRunnerProvider, setSelectedRunnerProvider] =
    useState<DittoeRunnerProvider | null>(null);
  const [runnerProvidersLoading, setRunnerProvidersLoading] = useState(false);
  const [isStarting, setIsStarting] = useState(false);

  const loadRunnerProviders = () => {
    setRunnerProvidersLoading(true);
    listDittoeRunnerProviders()
      .then((providers) => {
        setRunnerProviders(providers);
        setSelectedRunnerProvider(selectInitialDittoeRunnerProvider(providers));
        if (providers.length === 0) {
          toast.error('No configured DITTOE runner providers are available.');
        }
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
  };

  // Handle setup completion callback
  const handleSetupComplete = (
    success: boolean,
    message: string,
    pipelineMetadataGroupId?: string
  ) => {
    if (projectId) clearPendingWizardSave(projectId);
    if (success && pipelineMetadataGroupId) {
      setIsSetupComplete(true);
      setCreatedOrchestrationId(pipelineMetadataGroupId);
      loadRunnerProviders();
      onCreated?.(pipelineMetadataGroupId);
      // Handle successful completion with pipeline metadata group ID
      if (!onCreated) {
        setSearchParams((searchParams) => {
          const newSearchParams = new URLSearchParams(searchParams);
          newSearchParams.delete('get_started_with_everyarrow_wizard_open');
          newSearchParams.delete('source');
          newSearchParams.delete('target');
          newSearchParams.set('orchestration_id', pipelineMetadataGroupId);
          return newSearchParams;
        });
      }

      // Refresh the orchestrations list and set the selected orchestration
      mutateOrchestrations().then((updatedOrchestrations) => {
        const newOrchestration = updatedOrchestrations?.find(
          (o) => o.id === pipelineMetadataGroupId
        );
        if (newOrchestration) {
          setSelectedOrchestration(newOrchestration);
        }
      });

      mutateCache([
        'get_pipeline_metadata_groups',
        {
          include_pipeline_metadata: 'no',
          ...(projectId ? { project_id: projectId } : {}),
        },
      ]);
      mutateCache([
        'get_pipeline_metadata_groups',
        {
          include_pipeline_metadata: 'names_only',
          ...(projectId ? { project_id: projectId } : {}),
        },
      ]);

      emitCustomEvent(
        'mutateUsePipelineMetadataGroupsInPipelineGroupSelectBox'
      );

      toast.success(
        'Setup orchestration completed. Choose a runner to start now.'
      );
    } else {
      setPendingSave(null);
      setIsSetupComplete(false);
      setCreatedOrchestrationId(null);
      const failureMessage = success
        ? 'The backend did not return the created orchestration ID.'
        : message;
      dispatchPreparation({ type: 'SETUP_FAILED', message: failureMessage });
      toast.error(`Setup orchestration failed: ${failureMessage}`, {
        duration: 15000,
      });
    }
  };

  const handleStartNow = async () => {
    if (!createdOrchestrationId) {
      toast.error('The created orchestration ID is unavailable.');
      return;
    }
    if (!selectedRunnerProvider) {
      toast.error('Select an available runner provider.');
      return;
    }

    setIsStarting(true);
    try {
      await startOrchestrationAndClose(
        () =>
          startDittoeOrchestration(
            createdOrchestrationId,
            selectedRunnerProvider,
            projectId
          ),
        handleWizardClose
      );
      setSearchParams((previous) => {
        const next = new URLSearchParams(previous);
        next.set('orchestration_id', createdOrchestrationId);
        next.set('workspace_tab', 'runs');
        next.set('view', 'pipeline-logs');
        return next;
      });
      toast.success('Run requested. Opening Runs to track execution.');
    } catch (error) {
      toast.error(
        'Failed to start orchestration: ' +
          (error instanceof Error ? error.message : 'An error occurred')
      );
    } finally {
      setIsStarting(false);
    }
  };

  // Handle wizard close with proper state reset
  const handleWizardClose = () => {
    reviewAbort.current?.abort();
    // Reset the wizard store state
    reset();

    // Reset local component state
    setCurrentStep(0);
    setIsSaving(false);
    setPendingSave(null);
    setIsSetupComplete(false);
    dispatchPreparation({ type: 'EDIT' });
    setCreatedOrchestrationId(null);
    setRunnerProviders([]);
    setSelectedRunnerProvider(null);
    setRunnerProvidersLoading(false);
    setIsStarting(false);

    // Call the original onClose callback
    onClose();
  };

  const handleReview = async () => {
    reviewAbort.current?.abort();
    const controller = new AbortController();
    reviewAbort.current = controller;
    setIsSaving(true);
    setMappingProgress('Checking orchestration selections…');
    setMappingPercentage(undefined);
    try {
      try {
        validateOrchestrationEndpointSelection(
          { id: sourceServerId, name: sourceServerName },
          { id: targetServerId, name: targetServerName }
        );
      } catch (error) {
        toast.error((error as Error).message);
        return;
      }
      if (!projectId || !sourceServerId || !targetServerId) {
        toast.error(DITTOE_PROJECT_CONTEXT_MESSAGE);
        return;
      }
      const validation = validateDittoeResourceMappings(
        resourceMappings,
        sourceServerResources,
        targetDiscovery,
        { allowUnloadedFields: true }
      );
      if (!validation.valid) {
        toast.error(validation.message);
        return;
      }
      const name =
        orchestrationName.trim() ||
        `${sourceServerName} To ${targetServerName}`;
      try {
        const preparedMappings = await prepareWizardMappings(
          resourceMappings, sourceServerResources,
          reference => loadFields(projectId, 'SOURCE', reference, controller),
          controller.signal, (message, completed, total) => {
            setMappingProgress(message);
            setMappingPercentage(total > 0 ? Math.floor(completed / total * 100) : undefined);
          }, targetDiscovery?.target_definition?.field_name_rules,
          reference => loadFields(projectId, 'TARGET', reference, controller)
        );
        if (controller.signal.aborted) return;
        const completeValidation = validateDittoeResourceMappings(preparedMappings, sourceServerResources, targetDiscovery);
        if (!completeValidation.valid) throw new Error(completeValidation.message);
        updateResourceMappings(preparedMappings);
        setMappingProgress('');
        setMappingPercentage(undefined);
        const draft = buildDittoeWizardDraft({
          projectId,
          name,
          description:
            'Pipeline orchestrated using Get started with EveryArrow Wizard',
          sourceCustomerServerId: sourceServerId,
          targetCustomerServerId: targetServerId,
          perchEnvironment: await getDefaultPerchEnvironment(),
          sourceResources: sourceServerResources,
          mappings: preparedMappings,
        });
        if (controller.signal.aborted) return;
        const requestId = await submitDittoeWizardDraft(draft, false);
        setPendingSave(requestId);
        dispatchPreparation({ type: 'SAVE_STARTED', draft, requestId });
      } catch (error) {
        if (controller.signal.aborted) return;
        const message = (error as Error).message;
        dispatchPreparation({ type: 'PREVIEW_FAILED', message });
        const correlationId = createOperationCorrelationId();
        await reportClientOperationFailure({
          projectId,
          operation: 'create_orchestration',
          stage: 'prepare_wizard_draft',
          correlationId,
          message,
        });
        toast.error(`${message} (Reference ${correlationId})`, {
          duration: 3000,
        });
      }
    } finally {
      setIsSaving(false);
    }
  };

  const handleSubmit = async () => {
    if (preparation.phase !== 'REVIEW' || isSaving || pendingSave) return;
    setIsSaving(true);
    try {
      const requestId = await submitDittoeWizardDraft(preparation.draft, false);
      setPendingSave(requestId);
      dispatchPreparation({ type: 'SETUP_STARTED', requestId });
      toast.success('Orchestration creation started');
    } catch (error) {
      toast.error('Unable to create. Error: ' + (error as Error).message, {
        duration: 3000,
      });
    } finally {
      setIsSaving(false);
    }
  };

  const steps = useMemo(() => {
    const stepsArr: Step[] = [];

    // Step 0: Pick Source Server.
    stepsArr.push({
      label: 'Pick Source Server',
      component: (
        <div>
        <label className="mx-4 mb-4 block text-sm font-medium">Orchestration name
          <input aria-label="Orchestration name" className="mt-1 w-full rounded border px-3 py-2"
            value={orchestrationName} onChange={event => updateOrchestrationName(event.target.value)} />
        </label>
        <SelectServer
          supportedServer={sourceSupportedServer}
          serverConnectionDetails={sourceServerConnectionDetails}
          serverId={sourceServerId}
          serverName={sourceServerName}
          updateSupportedServer={updateSourceSupportedServer}
          updateServerConnectionDetails={updateSourceServerConnectionDetails}
          updateServerId={updateSourceServerId}
          updateServerName={updateSourceServerName}
          updateUsingExistingServer={updateUsingExistingSourceServer}
          updateServerTested={updateSourceServerTested}
          useAuthorizedSavedConnectionDiscovery
          projectId={projectId}
        />
        </div>
      ),
      validate: () => {
        if (!orchestrationName.trim()) { toast.error('Enter an orchestration name.'); return false; }
        if (!usingExistingSourceServer && !sourceSupportedServer) {
          toast.error('Please select a source server.');
          return false;
        }
        return true;
      },
    });

    // Step 1: Source Server Credentials — only if creating a new server.
    if (!usingExistingSourceServer) {
      stepsArr.push({
        label: 'Source Server Credentials',
        component: (
          <ServerDetails
            serverName={sourceServerName}
            supportedServer={sourceSupportedServer}
            serverConnectionDetails={sourceServerConnectionDetails}
            updateServerName={updateSourceServerName}
            updateServerConnectionDetails={updateSourceServerConnectionDetails}
            updateServerTested={updateSourceServerTested}
          />
        ),
        validate: () => {
          if (!sourceServerName) {
            toast.error('Please provide a valid source server name.');
            return false;
          }
          // Additional validations (e.g. connection details) can be added here.
          return true;
        },
        onNext: async () => {
          if (!sourceSupportedServer) {
            toast.error('Please select a source server.');
            return false;
          }

          if (!sourceServerTested) {
            toast.error(
              'Server must be tested successfully before proceeding.'
            );
            return false;
          }

          if (!sourceServerName) {
            toast.error('Source server name must not be null or empty');
            return false;
          }

          if (!projectId) {
            toast.error(DITTOE_PROJECT_CONTEXT_MESSAGE);
            return false;
          }
          toast.info('Saving connection');
          try {
            await createAndActivateWizardConnection(
              () =>
                createCustomerServer(
                  sourceSupportedServer,
                  sourceServerName,
                  sourceServerConnectionDetails
                ),
              (customerServerId) => {
                updateSourceServerId(customerServerId);
                updateUsingExistingSourceServer(true);
              }
            );
          } catch (error) {
            toast.error(
              'Connection was saved but could not be added to this project: ' +
                (error as Error).message
            );
          }

          // always returning false because consider all possible cases:
          // if server was not created due to any error, it will remain on current step number
          // if server was created, usingExistingServer will be set to true and this step will be hidden. it will remain on current step number but the next step on same number would automatically be selected
          return false;
        },
      });
    }

    // Step 2: Source Server Resources.
    stepsArr.push({
      label: 'Source Server Resources',
      component: (
        <ServerResources
          serverName={sourceServerName}
          serverConnectionDetails={sourceServerConnectionDetails}
          supportedServer={sourceSupportedServer}
          serverResources={sourceServerResources}
          updateServerResources={updateSourceServerResources}
          resourceType="source"
          projectId={projectId}
          customerServerId={sourceServerId}
          discoveryMode="dittoe"
        />
      ),
      validate: () => {
        if (sourceServerResources.length === 0) {
          toast.error('Please select at least one resource.');
          return false;
        }

        return true;
      },
    });

    // Step 3: Pick Target Server.
    stepsArr.push({
      label: 'Pick Target Server',
      component: (
        <SelectServer
          supportedServer={targetSupportedServer}
          serverConnectionDetails={targetServerConnectionDetails}
          serverId={targetServerId}
          serverName={targetServerName}
          updateSupportedServer={updateTargetSupportedServer}
          updateServerConnectionDetails={updateTargetServerConnectionDetails}
          updateServerId={updateTargetServerId}
          updateServerName={updateTargetServerName}
          updateUsingExistingServer={updateUsingExistingTargetServer}
          updateServerTested={updateTargetServerTested}
          useAuthorizedSavedConnectionDiscovery
          projectId={projectId}
        />
      ),
      validate: () => {
        if (!usingExistingTargetServer && !targetSupportedServer) {
          toast.error('Please select a target server.');
          return false;
        }
        return true;
      },
    });

    // Step 4: Target Server Credentials — only if creating a new server.
    if (!usingExistingTargetServer) {
      stepsArr.push({
        label: 'Target Server Credentials',
        component: (
          <ServerDetails
            serverName={targetServerName}
            supportedServer={targetSupportedServer}
            serverConnectionDetails={targetServerConnectionDetails}
            updateServerName={updateTargetServerName}
            updateServerConnectionDetails={updateTargetServerConnectionDetails}
            updateServerTested={updateTargetServerTested}
          />
        ),
        validate: () => {
          if (!targetServerName) {
            toast.error('Please provide a valid target server name.');
            return false;
          }
          return true;
        },
        onNext: async () => {
          if (!targetSupportedServer) {
            toast.error('Please select a target server.');
            return false;
          }

          if (!targetServerTested) {
            toast.error(
              'Server must be tested successfully before proceeding.'
            );
            return false;
          }

          if (!targetServerName) {
            toast.error('Target server name must not be null or empty');
            return false;
          }

          if (!projectId) {
            toast.error(DITTOE_PROJECT_CONTEXT_MESSAGE);
            return false;
          }
          toast.info('Saving connection');
          try {
            await createAndActivateWizardConnection(
              () =>
                createCustomerServer(
                  targetSupportedServer,
                  targetServerName,
                  targetServerConnectionDetails
                ),
              (customerServerId) => {
                updateTargetServerId(customerServerId);
                updateUsingExistingTargetServer(true);
              }
            );
          } catch (error) {
            toast.error(
              'Connection was saved but could not be added to this project: ' +
                (error as Error).message
            );
          }

          // always returning false because consider all possible cases:
          // if server was not created due to any error, it will remain on current step number
          // if server was created, usingExistingServer will be set to true and this step will be hidden. it will remain on current step number but the next step on same number would automatically be selected
          return false;
        },
      });
    }

    // Step 5: Target Resource Mapping & Naming (Last Step).
    stepsArr.push({
      label: 'Map target resources',
      component:
        preparation.phase === 'SETUP' ? (
          <SetupOrchestrationProgress
            requestId={preparation.requestId}
            orchestrationName={preparation.draft.name}
            {...(projectId ? { projectId } : {})}
            onComplete={handleSetupComplete}
          />
        ) : preparation.phase === 'REVIEW' ? (
          <DittoeWizardReview
            draft={preparation.draft}
            preview={preparation.preview}
            setupError={preparation.setupError}
            onEdit={() => dispatchPreparation({ type: 'EDIT' })}
          />
        ) : (
          <div className="flex flex-col gap-3">
            <div
              className="mx-4 rounded-md border border-blue-200 bg-blue-50 px-4 py-3 text-sm text-gray-800"
              data-testid="orchestration-endpoint-review"
            >
              <span className="font-semibold">Confirm data direction:</span>{' '}
              {`${sourceServerName || 'Source connection'} (#${
                sourceServerId ?? 'missing'
              }) → ${targetServerName || 'Target connection'} (#${
                targetServerId ?? 'missing'
              })`}
            </div>
            {projectId ? (
              <DittoeResourceMapping
                projectId={projectId}
                sourceResources={sourceServerResources}
                targetDiscovery={targetDiscovery}
                targetDiscoveryError={targetDiscoveryError as Error | undefined}
                targetDiscoveryLoading={targetDiscoveryLoading}
                targetDiscoveryProgress={targetDiscoveryProgress}
                previewError={preparation.previewError}
                mappings={resourceMappings}
                onMappingsChange={(next) => {
                  updateResourceMappings(next);
                  dispatchPreparation({ type: 'EDIT' });
                }}
                orchestrationName={orchestrationName}
                onOrchestrationNameChange={(name) => {
                  updateOrchestrationName(name);
                  dispatchPreparation({ type: 'EDIT' });
                }}
              />
            ) : (
              <div role="alert" className="p-4 text-red-700">
                {DITTOE_PROJECT_CONTEXT_MESSAGE}
              </div>
            )}
          </div>
        ),
      validate: () => {
        const validationResult = validateDittoeResourceMappings(
          resourceMappings,
          sourceServerResources,
          targetDiscovery,
          { allowUnloadedFields: true }
        );
        if (!validationResult.valid) {
          toast.error(validationResult.message);
          return false;
        }

        return true;
      },
    });

    return stepsArr;
  }, [
    projectId,
    orchestrationName,
    sourceServerId,
    sourceServerName,
    usingExistingSourceServer,
    sourceSupportedServer,
    sourceServerConnectionDetails,
    sourceServerResources,
    sourceServerTested,
    targetServerId,
    targetServerName,
    usingExistingTargetServer,
    targetSupportedServer,
    targetServerConnectionDetails,
    targetServerTested,
    resourceMappings,
    preparation,
    targetDiscovery,
    targetDiscoveryError,
    targetDiscoveryLoading,
    targetDiscoveryProgress,
    updateSourceSupportedServer,
    updateSourceServerConnectionDetails,
    updateSourceServerName,
    updateSourceServerId,
    updateSourceServerResources,
    updateUsingExistingSourceServer,
    updateSourceServerTested,
    updateTargetSupportedServer,
    updateTargetServerConnectionDetails,
    updateTargetServerName,
    updateTargetServerId,
    updateUsingExistingTargetServer,
    updateTargetServerTested,
    updateResourceMappings,
    updateOrchestrationName,
    isSetupComplete,
    handleSetupComplete,
  ]);

  useEffect(() => {
    if (!supportedServers) return;

    const sourceParam = searchParams.get('source');
    const targetParam = searchParams.get('target');

    if (sourceParam) {
      const server: SupportedServer | null =
        supportedServers.find(
          (supportedServer) => supportedServer.name === sourceParam
        ) ?? null;
      if (!server) {
        toast.error('Unsupported server: ' + sourceParam);
      }
      updateSourceSupportedServer(server);
      setCurrentStep(1);
    }
    if (targetParam) {
      const server: SupportedServer | null =
        supportedServers.find(
          (supportedServer) => supportedServer.name === targetParam
        ) ?? null;
      if (!server) {
        toast.error('Unsupported server: ' + targetParam);
      }
      updateTargetSupportedServer(server);
    }
  }, [
    searchParams,
    steps,
    supportedServers,
    updateSourceSupportedServer,
    updateTargetSupportedServer,
  ]);

  const currentStepLabel = steps[currentStep]?.label;
  useLayoutEffect(() => {
    if (isOpen && stepContentRef.current) stepContentRef.current.scrollTop = 0;
  }, [currentStep, currentStepLabel, isOpen]);

  const goToNextStep = async () => {
    setIsSaving(true);
    setMappingProgress('Loading the next step…');
    setMappingPercentage(undefined);
    try {
      const currentStepObj = steps[currentStep];
      // First, validate the current step.
      if (currentStepObj.validate && !currentStepObj.validate()) {
        return;
      }

      // If there's an onNext function, run it.
      if (currentStepObj.onNext) {
        const result = await currentStepObj.onNext();
        if (!result) {
          return;
        }
      }

      const nextStep = currentStep + 1;
      if (nextStep < steps.length) {
        setCurrentStep(nextStep);
      }
    } finally {
      setIsSaving(false);
    }
  };

  const goToPreviousStep = () => {
    if (currentStep > 0) {
      dispatchPreparation({ type: 'EDIT' });
      setCurrentStep(currentStep - 1);
    }
  };

  const renderTitle = () => (
    <div className="flex items-center justify-between px-4 py-2">
      <img src="/images/logo.svg" alt="EveryArrow Logo" className="h-8" />
      <div className="flex flex-col items-center gap-1 text-gray-800">
        <p className="text-xl font-semibold">{title || 'Get Started With EveryArrow'}</p>
        <ProjectContextLabel projectId={projectId} />
      </div>
      <Button icon="close" onClick={handleWizardClose} className="text-gray-600" />
    </div>
  );

  return (
    <Popup
      className="!bg-white text-gray-900 [color-scheme:light]"
      visible={isOpen}
      onHiding={handleWizardClose}
      titleRender={renderTitle}
      height="95vh"
      width="90vw"
      showCloseButton={false}
      animation={{
        show: { type: 'fade', duration: 300 },
      }}
    >
      <div className="flex flex-col gap-3 h-full bg-white text-gray-900">
        {!projectId && (
          <div
            className="mx-6 rounded-md border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700"
            role="alert"
          >
            {DITTOE_PROJECT_CONTEXT_MESSAGE}
          </div>
        )}
        <ServerContext
          sourceServer={{
            type: sourceSupportedServer?.name ?? '',
            name: sourceServerName ?? '',
            isConfigured: sourceServerTested,
          }}
          targetServer={{
            type: targetSupportedServer?.name ?? '',
            name: targetServerName ?? '',
            isConfigured: targetServerTested,
          }}
        />

        {/* Stepper Section */}
        <Stepper
          steps={steps.map((step) => step.label)}
          currentStep={currentStep}
          // updateStep={(Val) => setCurrentStep(Val)}
        />

        <div ref={stepContentRef} className="min-h-0 flex-1 overflow-y-auto">
          {pendingSave || isSaving ? (
            <SetupOrchestrationProgress requestId={pendingSave} onComplete={handleSetupComplete}
              preparationMessage={mappingProgress || 'Submitting orchestration for validation and saving…'}
              preparationProgress={mappingPercentage} />
          ) : steps[currentStep].component}
        </div>

        {/* Navigation Buttons */}
        {currentStep === steps.length - 1 && preparation.phase !== 'REVIEW' && preparation.phase !== 'SETUP' && (
          <DittoeReviewFeedback mappings={resourceMappings} sources={sourceServerResources}
            discovery={targetDiscovery} loading={targetDiscoveryLoading} error={targetDiscoveryError} />
        )}
        <div className="flex mt-auto justify-between px-6 py-4 border-t border-gray-200">
          <Button
            text="Previous"
            disabled={
              currentStep === 0 || isSaving || !!pendingSave || preparation.phase === 'SETUP'
            }
            onClick={goToPreviousStep}
            className="h-11 w-36 bg-gray-700 text-white rounded-md hover:bg-gray-800"
          />
          <div className="flex gap-2 items-end">
            {isSetupComplete ? (
              <OrchestrationStartNowActions
                canStart={createdOrchestrationId != null}
                providers={runnerProviders}
                selectedProvider={selectedRunnerProvider}
                providersLoading={runnerProvidersLoading}
                isStarting={isStarting}
                onProviderChange={setSelectedRunnerProvider}
                onClose={handleWizardClose}
                onStart={handleStartNow}
              />
            ) : (
              <Button
                text={
                  currentStep !== steps.length - 1
                    ? 'Next'
                    : preparation.phase === 'REVIEW'
                      ? 'Save orchestration'
                      : preparation.phase === 'SETUP'
                        ? 'Setting up…'
                        : 'Save orchestration'
                }
                onClick={
                  currentStep !== steps.length - 1
                    ? goToNextStep
                    : preparation.phase === 'REVIEW'
                      ? handleSubmit
                      : handleReview
                }
                className="h-11 w-36 bg-[#FF9935] text-white rounded-md hover:bg-[#A7DDE8]"
                disabled={
                  isSaving || !!pendingSave || preparation.phase === 'SETUP' || !projectId
                  || (currentStep === steps.length - 1 && preparation.phase !== 'REVIEW' &&
                    (targetDiscoveryLoading || !!targetDiscoveryError ||
                      !validateDittoeResourceMappings(resourceMappings, sourceServerResources, targetDiscovery, { allowUnloadedFields: true }).valid))
                }
              />
            )}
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

export default React.memo(GetStartedWithEveryArrowWizard);
