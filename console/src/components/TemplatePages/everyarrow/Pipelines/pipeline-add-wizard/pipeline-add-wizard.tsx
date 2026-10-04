import { prepareWizardMappings } from '../../../../../dittoe/prepareWizardMappings';
import ProjectContextLabel from '../../../../ProjectContextLabel';
import { useWarnBeforeLeaving } from '../../../../../projects/useWarnBeforeLeaving';
import { useCallback, useEffect, useMemo, useReducer, useRef, useState } from 'react';
import { Button, Popup } from '../../../../everyarrow-controls';
import { toast } from 'sonner';
import { useSearchParams } from 'react-router-dom';
import ServerResources from '../../../../ServerResources';
import Loader from '../../../../Loader';
import { sendQuery } from '../../../../../hooks/useBackend';
import Stepper from '../../../../Stepper';
import ServerDetails from '../../../../ServerDetails';
import useSupportedServers from '../../../../../hooks/useSupportedServers';
import { SupportedServer } from '../../../../../models/everyarrow/SupportedServer';
import SelectServer from '../../../../SelectServer';
import {
  createCustomerServer,
  getDefaultPerchEnvironment,
  initializeBehaviors,
} from '../../utils';
import { usePipelineAddWizardStore } from './store';
import PipelineMetadataGroupView from '../../../../../models/everyarrow/PipelineMetadataGroupView';
import { usePipelineStore } from '../pipeline-editor/store';
import { emitCustomEvent } from 'react-custom-events';
import {
  createOperationCorrelationId,
  reportClientOperationFailure,
} from '../../../../../services/clientOperationFailure';
import { DITTOE_PROJECT_CONTEXT_MESSAGE } from '../../../../../dittoe/projectContext';
import DittoeResourceMapping from '../../../../DittoeResourceMapping';
import DittoeWizardReview from '../../../../DittoeWizardReview';
import DittoeReviewFeedback from '../../../../DittoeReviewFeedback';
import SetupOrchestrationProgress from '../../../../SetupOrchestrationProgress';
import { useWizardFieldLoader, useDittoeResourceDiscovery } from '../../../../../hooks/useDittoeResourceDiscovery';
import {
  buildDittoeWizardDraft,
  validateDittoeResourceMappings,
  type DittoeResourceMapping as DittoeResourceMappingModel,
} from '../../../../../dittoe/targetMapping';
import {
  dittoeWizardPreparationReducer,
  initialDittoeWizardPreparationState,
  clearPendingWizardSave,
  readPendingWizardSave,
  submitDittoeWizardDraft,
} from '../../../../../dittoe/wizardDraftService';
import { unwrapResponse } from '../../../../../utils/unwrapResponse';
import { createAndActivateWizardConnection } from '../../../../../dittoe/wizardConnectionActivation';
import { resetPipelineWizardSession } from '../../../../../dittoe/pipelineWizardSession';

interface Step {
  label: string;
  component: JSX.Element;
  validate?: () => boolean;
  onNext?: () => Promise<boolean> | boolean;
}

export const PipelineAddWizard = ({
  isOpen,
  onClose,
  projectId,
}: {
  isOpen: boolean;
  onClose: () => void;
  projectId?: string | undefined;
}) => {
  const loadFields = useWizardFieldLoader(isOpen);
  useWarnBeforeLeaving(isOpen);
  const { data: supportedServers } = useSupportedServers();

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
    reset,
  } = usePipelineAddWizardStore((state) => state);

  const [searchParams, setSearchParams] = useSearchParams();
  const [currentStep, setCurrentStep] = useState(0);
  const [isSaving, setIsSaving] = useState(false);
  const [mappingProgress, setMappingProgress] = useState('');
  const [pendingSave, setPendingSave] = useState<string | null>(null);
  useEffect(() => {
    if (isOpen) setPendingSave(readPendingWizardSave(projectId, true));
  }, [isOpen, projectId]);
  const reviewAbort = useRef<AbortController | null>(null);
  useEffect(() => {
    if (!isOpen) reviewAbort.current?.abort();
    return () => reviewAbort.current?.abort();
  }, [isOpen]);
  const [resourceMappings, setResourceMappings] = useState<
    DittoeResourceMappingModel[]
  >([]);
  const [preparation, dispatchPreparation] = useReducer(
    dittoeWizardPreparationReducer,
    initialDittoeWizardPreparationState
  );
  const [existingGroupIds, setExistingGroupIds] = useState<string[]>([]);
  const [completionRecovery, setCompletionRecovery] = useState<{
    pipelineMetadataGroupId: string;
    message: string;
  } | null>(null);
  const {
    data: targetDiscovery,
    error: targetDiscoveryError,
    isLoading: targetDiscoveryLoading,
    progress: targetDiscoveryProgress,
  } = useDittoeResourceDiscovery(isOpen ? projectId : undefined, targetServerId, 'TARGET', true);
  const updateMetadata = usePipelineStore((state) => state.updateMetadata);

  const handleWizardClose = useCallback(() => {
    reviewAbort.current?.abort();
    resetPipelineWizardSession({
      resetStore: reset,
      resetCurrentStep: () => setCurrentStep(0),
      resetSaving: () => setIsSaving(false),
      resetMappings: () => setResourceMappings([]),
      resetExistingGroups: () => setExistingGroupIds([]),
      resetCompletionRecovery: () => setCompletionRecovery(null),
      resetPreparation: () => dispatchPreparation({ type: 'EDIT' }),
    });
    onClose();
  }, [onClose, reset]);

  const handleReview = async () => {
    reviewAbort.current?.abort();
    const controller = new AbortController();
    reviewAbort.current = controller;
    setIsSaving(true);
    setMappingProgress('');
    try {
      if (!projectId || !sourceServerId || !targetServerId) {
        toast.error(DITTOE_PROJECT_CONTEXT_MESSAGE);
        return;
      }
      const mappingValidation = validateDittoeResourceMappings(
        resourceMappings,
        sourceServerResources,
        targetDiscovery,
        { allowUnloadedFields: true }
      );
      if (!mappingValidation.valid) {
        toast.error(mappingValidation.message);
        return;
      }
      try {
        const preparedMappings = await prepareWizardMappings(
          resourceMappings, sourceServerResources,
          reference => loadFields(projectId, 'SOURCE', reference, controller),
          controller.signal, setMappingProgress, targetDiscovery?.target_definition?.field_name_rules,
          reference => loadFields(projectId, 'TARGET', reference, controller)
        );
        if (controller.signal.aborted) return;
        const completeValidation = validateDittoeResourceMappings(preparedMappings, sourceServerResources, targetDiscovery);
        if (!completeValidation.valid) throw new Error(completeValidation.message);
        setResourceMappings(preparedMappings);
        setMappingProgress('');
        const pipelineName = resourceMappings[0]?.pipelineName.trim();
        const draft = buildDittoeWizardDraft({
          projectId,
          name: `${pipelineName} Orchestration`,
          description:
            'Pipeline orchestrated using Get started with EveryArrow Wizard',
          sourceCustomerServerId: sourceServerId,
          targetCustomerServerId: targetServerId,
          perchEnvironment: await getDefaultPerchEnvironment(),
          sourceResources: sourceServerResources,
          mappings: preparedMappings,
        });
        if (controller.signal.aborted) return;
        const requestId = await submitDittoeWizardDraft(draft, true);
        setPendingSave(requestId);
        dispatchPreparation({ type: 'SAVE_STARTED', draft, requestId });
      } catch (error) {
        if (controller.signal.aborted) return;
        const message = (error as Error).message;
        dispatchPreparation({ type: 'PREVIEW_FAILED', message });
        const correlationId = createOperationCorrelationId();
        await reportClientOperationFailure({
          ...(projectId ? { projectId } : {}),
          operation: 'create_pipeline',
          stage: 'prepare_pipeline_metadata',
          correlationId,
          message,
        });
        toast.error(`${message} (Reference ${correlationId})`, {
          duration: 3000,
        });
        return;
      }
    } finally {
      setIsSaving(false);
    }
  };

  const handleSubmit = async () => {
    if (preparation.phase !== 'REVIEW') return;
    setIsSaving(true);
    try {
      const groups = unwrapResponse(
        await sendQuery(null, {
          type: 'get_pipeline_metadata_groups',
          params: {
            include_pipeline_metadata: 'no',
            ...(projectId ? { project_id: projectId } : {}),
          },
        })
      );
      setExistingGroupIds(
        Array.isArray(groups)
          ? groups.flatMap((group) =>
              typeof group?.id === 'string' ? [group.id] : []
            )
          : []
      );
      const requestId = await submitDittoeWizardDraft(preparation.draft, true);
      setPendingSave(requestId);
      setCompletionRecovery(null);
      dispatchPreparation({ type: 'SETUP_STARTED', requestId });
      toast.success('Pipeline creation started');
    } catch (error) {
      toast.error(
        'Unable to create pipeline. Error: ' + (error as Error).message
      );
    } finally {
      setIsSaving(false);
    }
  };

  const loadCompletedPipeline = useCallback(
    async (pipelineMetadataGroupId: string) => {
      setIsSaving(true);
      try {
        emitCustomEvent('mutateUsePipelineMetadataNamesInPipelineSelectBox');
        const orchestration: PipelineMetadataGroupView = await sendQuery(null, {
          type: 'get_pipeline_metadata_group',
          params: {
            id: pipelineMetadataGroupId,
            include_pipeline_metadata: 'full',
          },
        });
        const pipelineMetadata = orchestration?.pipelineMetadataList?.[0];
        if (!pipelineMetadata) {
          throw new Error('The completed pipeline could not be loaded.');
        }
        initializeBehaviors(pipelineMetadata);
        updateMetadata(pipelineMetadata);
        setSearchParams((current) => ({
          ...Object.fromEntries(current),
          pipeline_metadata_id: pipelineMetadata.id,
        }));
        toast.success('Pipeline created successfully');
        handleWizardClose();
      } catch (error) {
        const message = (error as Error).message;
        setCompletionRecovery({ pipelineMetadataGroupId, message });
        toast.error(
          `Pipeline setup completed, but the result could not be opened: ${message}`
        );
      } finally {
        setIsSaving(false);
      }
    },
    [handleWizardClose, setSearchParams, updateMetadata]
  );

  const handleSetupComplete = useCallback(
    (success: boolean, message: string, pipelineMetadataGroupId?: string) => {
      if (projectId) clearPendingWizardSave(projectId, true);
      if (!success || !pipelineMetadataGroupId) {
        setPendingSave(null);
        dispatchPreparation({ type: 'SETUP_FAILED', message });
        return;
      }
      void loadCompletedPipeline(pipelineMetadataGroupId);
    },
    [loadCompletedPipeline, projectId]
  );

  const steps = useMemo(() => {
    const stepsArr: Step[] = [];

    // Step 0: Pick Source Server.
    stepsArr.push({
      label: 'Pick Source Server',
      component: (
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
      ),
      validate: () => {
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

    // Step 2: Source Resource.
    stepsArr.push({
      label: 'Source Resource',
      component: (
        <ServerResources
          serverName={sourceServerName}
          serverConnectionDetails={sourceServerConnectionDetails}
          supportedServer={sourceSupportedServer}
          serverResources={sourceServerResources}
          updateServerResources={updateSourceServerResources}
          maxSelectableResources={1}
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

    // Step 5: Target Resource.
    stepsArr.push({
      label: 'Target Resource',
      component: completionRecovery ? (
        <div className="m-4 space-y-3 rounded border border-amber-200 bg-amber-50 p-4">
          <p role="alert" className="text-sm text-amber-900">
            Pipeline setup completed, but the created pipeline could not be
            opened: {completionRecovery.message}
          </p>
          <p className="text-sm text-amber-900">
            Retry opening the completed pipeline. This will not submit setup
            again.
          </p>
        </div>
      ) : preparation.phase === 'SETUP' ? (
        <SetupOrchestrationProgress
          requestId={preparation.requestId}
          orchestrationName={preparation.draft.name}
          existingOrchestrationIds={existingGroupIds}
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
      ) : projectId ? (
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
            setResourceMappings(next);
            dispatchPreparation({ type: 'EDIT' });
          }}
        />
      ) : (
        <div role="alert" className="p-4 text-red-700">
          {DITTOE_PROJECT_CONTEXT_MESSAGE}
        </div>
      ),
      validate: () => {
        const result = validateDittoeResourceMappings(
          resourceMappings,
          sourceServerResources,
          targetDiscovery,
          { allowUnloadedFields: true }
        );
        if (!result.valid) {
          toast.error(result.message);
        }
        return result.valid;
      },
    });

    return stepsArr;
  }, [
    projectId,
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
    completionRecovery,
    existingGroupIds,
    targetDiscovery,
    targetDiscoveryError,
    targetDiscoveryLoading,
    targetDiscoveryProgress,
    handleSetupComplete,
    updateSourceSupportedServer,
    updateSourceServerConnectionDetails,
    updateSourceServerName,
    updateSourceServerId,
    updateUsingExistingSourceServer,
    updateSourceServerTested,
    updateTargetSupportedServer,
    updateTargetServerConnectionDetails,
    updateTargetServerName,
    updateTargetServerId,
    updateUsingExistingTargetServer,
    updateTargetServerTested,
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
  }, [searchParams, steps, supportedServers]);

  const goToNextStep = async () => {
    setIsSaving(true);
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
        <p className="text-xl font-semibold">Create Pipeline</p>
        <ProjectContextLabel projectId={projectId} />
      </div>
      <Button
        icon="close"
        onClick={handleWizardClose}
        className="text-gray-600"
      />
    </div>
  );

  return (
    <Popup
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
      <div className="flex flex-col gap-6 h-full">
        {!projectId && (
          <div
            className="mx-6 rounded-md border border-red-200 bg-red-50 px-4 py-3 text-sm text-red-700"
            role="alert"
          >
            {DITTOE_PROJECT_CONTEXT_MESSAGE}
          </div>
        )}
        {/* Stepper Section */}
        <Stepper
          steps={steps.map((step) => step.label)}
          currentStep={currentStep}
          // updateStep={(Val) => setCurrentStep(Val)}
        />

        <div className="flex-1 overflow-y-auto">
          {pendingSave ? <SetupOrchestrationProgress requestId={pendingSave} onComplete={handleSetupComplete} /> : isSaving ? (
            <div role="status" className="p-8 text-center text-gray-800">
              <p>{mappingProgress || 'Submitting pipeline for validation and saving…'}</p>
              <p className="mt-2 text-sm">No pipeline is running. Progress measures completed work, not elapsed time.</p>
            </div>
          ) : steps[currentStep].component}
        </div>

        {/* Navigation Buttons */}
        {currentStep === steps.length - 1 && preparation.phase !== 'REVIEW' && preparation.phase !== 'SETUP' && !completionRecovery && (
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
          <div className="flex gap-2 items-center">
            <Button
              text={
                currentStep !== steps.length - 1
                  ? 'Next'
                  : completionRecovery
                    ? 'Retry opening'
                    : preparation.phase === 'REVIEW'
                      ? 'Save pipeline'
                      : preparation.phase === 'SETUP'
                        ? 'Setting up…'
                        : 'Save pipeline'
              }
              onClick={
                currentStep !== steps.length - 1
                  ? goToNextStep
                  : completionRecovery
                    ? () =>
                        loadCompletedPipeline(
                          completionRecovery.pipelineMetadataGroupId
                        )
                    : preparation.phase === 'REVIEW'
                      ? handleSubmit
                      : handleReview
              }
              className="h-11 w-36 bg-[#FF9935] text-white rounded-md hover:bg-[#A7DDE8]"
              disabled={
                isSaving || !!pendingSave ||
                !projectId ||
                (currentStep === steps.length - 1 && preparation.phase !== 'REVIEW' && !completionRecovery &&
                  (targetDiscoveryLoading || !!targetDiscoveryError ||
                    !validateDittoeResourceMappings(resourceMappings, sourceServerResources, targetDiscovery, { allowUnloadedFields: true }).valid)) ||
                (preparation.phase === 'SETUP' && !completionRecovery)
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
