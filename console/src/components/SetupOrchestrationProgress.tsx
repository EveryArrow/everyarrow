import React, { useCallback, useEffect, useRef, useState } from 'react';
import { sendQuery } from '../hooks/useBackend';
import { unwrapResponse } from '../utils/unwrapResponse';
import OrchestrationProgressView from './OrchestrationProgressView';
import { useSocketStore } from '../store/socketStore';
import { useSocketEvents } from '../hooks/useSocketEvents';
import { SocketEvents } from '../enums/SocketEvents';

interface SetupOrchestrationProgressProps {
  requestId: string | null;
  preparationMessage?: string;
  preparationProgress?: number | undefined;
  orchestrationName?: string | null;
  existingOrchestrationIds?: string[];
  projectId?: string;
  onComplete?: (success: boolean, message: string, pipelineMetadataGroupId?: string) => void;
}

interface SetupUpdate {
  requestId: string;
  message?: string;
  currentStep?: number;
  totalSteps?: number;
  completed?: boolean;
  success?: boolean;
  pipelineMetadataGroupId?: string;
}

export const SetupOrchestrationProgress: React.FC<SetupOrchestrationProgressProps> = ({ requestId, onComplete, preparationMessage, preparationProgress }) => {
  const [currentStep, setCurrentStep] = useState(0);
  const [totalSteps, setTotalSteps] = useState(0);
  const [message, setMessage] = useState('Waiting for setup progress…');
  const [outcome, setOutcome] = useState<'pending' | 'saved' | 'failed'>('pending');
  const completed = useRef(false);
  const { safeEmit } = useSocketStore();

  useEffect(() => {
    completed.current = false;
    setCurrentStep(0);
    setTotalSteps(0);
    setOutcome('pending');
    setMessage('Waiting for setup progress…');
  }, [requestId]);

  const receiveUpdate = useCallback((data: unknown) => {
    try {
      const update = (typeof data === 'string' ? JSON.parse(data) : data) as SetupUpdate;
      if (!update || typeof update !== 'object') throw new Error('Invalid setup status');
      if (typeof update.requestId !== 'string') throw new Error('Missing setup identity');
      if (update.requestId !== requestId || completed.current) return;
      if (update.completed) {
        completed.current = true;
        const success = update.success === true && !!update.pipelineMetadataGroupId;
        const text = success ? 'Orchestration saved. No pipelines have started yet.'
          : update.success ? 'Setup did not return an orchestration ID.'
          : update.message || 'Setup failed.';
        setOutcome(success ? 'saved' : 'failed');
        setMessage(text);
        onComplete?.(success, text, update.pipelineMetadataGroupId);
        return;
      }
      if (typeof update.currentStep === 'number' && Number.isFinite(update.currentStep) && update.currentStep >= 0) setCurrentStep(update.currentStep);
      if (typeof update.totalSteps === 'number' && Number.isFinite(update.totalSteps) && update.totalSteps > 0) setTotalSteps(update.totalSteps);
      if (update.message) setMessage(update.message);
    } catch {
      setMessage('Unable to read setup progress. Waiting for a valid status update…');
    }
  }, [requestId, onComplete]);
  useSocketEvents(SocketEvents.setup_orchestration_update, receiveUpdate);

  useEffect(() => {
    if (!requestId || outcome !== 'pending') return;
    let cancelled = false;
    let timer: ReturnType<typeof setTimeout>;
    const readStatus = async () => {
      try {
        const result = await sendQuery(null, {
          type: 'get_dittoe_setup_status', params: { request_id: requestId },
        });
        if (!cancelled && !completed.current) receiveUpdate(unwrapResponse(result));
      } catch {
        if (!cancelled && !completed.current) setMessage('Unable to retrieve save status. Retrying status only—do not submit again.');
      } finally {
        if (!cancelled && !completed.current) timer = setTimeout(readStatus, 5000);
      }
    };
    void readStatus();
    return () => { cancelled = true; clearTimeout(timer); };
  }, [requestId, outcome, receiveUpdate]);

  useEffect(() => {
    if (!requestId || outcome !== 'pending') return;
    // Replay the existing request-scoped monitor, never infer success from a catalog name.
    const monitor = () => safeEmit(SocketEvents.setup_orchestration_monitor, requestId);
    monitor();
    const timer = window.setInterval(monitor, 5000);
    return () => window.clearInterval(timer);
  }, [requestId, safeEmit, outcome]);

  if (!requestId && !preparationMessage) return null;
  const percentage = outcome === 'saved' ? 100 : totalSteps > 0 ? Math.min(99, Math.round(currentStep / totalSteps * 100)) : 0;
  // Discovery and the first setup stage are active work, not a stalled 0%.
  const measuredProgress = requestId ? percentage : preparationProgress;
  const visibleProgress = measuredProgress !== undefined && measuredProgress > 0
    ? measuredProgress : undefined;
  return (
    <OrchestrationProgressView value={visibleProgress}
      title={!requestId ? 'Preparing orchestration' : outcome === 'saved' ? 'Saved — not running' : 'Saving orchestration'}
      message={requestId ? message : preparationMessage ?? ''}>
      {requestId && <p className="text-xs text-gray-500">Save reference: {requestId}</p>}
      {totalSteps > 0 && outcome === 'pending' && <p className="text-sm text-gray-600">{currentStep} of {totalSteps} setup stages completed. Percentage measures work, not elapsed time.</p>}
      {outcome === 'pending' && <p className="text-sm text-gray-600">This saves the orchestration; it does not run pipelines.</p>}
    </OrchestrationProgressView>
  );
};

export default SetupOrchestrationProgress;
