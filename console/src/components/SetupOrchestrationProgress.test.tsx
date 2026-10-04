// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import SetupOrchestrationProgress from './SetupOrchestrationProgress';
import { sendQuery } from '../hooks/useBackend';

const mocks = vi.hoisted(() => ({ emit: vi.fn(), update: (() => {}) as (data: string) => void }));
vi.mock('../hooks/useBackend', () => ({ sendQuery: vi.fn().mockResolvedValue({ requestId: 'request', completed: false }) }));
vi.mock('../store/socketStore', () => ({ useSocketStore: () => ({ safeEmit: mocks.emit }) }));
vi.mock('../hooks/useSocketEvents', () => ({ useSocketEvents: (_event: string, handler: (data: string) => void) => { mocks.update = handler; } }));
vi.mock('./progress-ring', () => ({ ProgressRing: ({ value, title }: { value?: number; title: string }) => <p>{title}: {value === undefined ? 'Working…' : `${value}%`}</p> }));

it('requires request completion, reaches 100%, and ignores stale or repeated updates', async () => {
  vi.useFakeTimers();
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  const complete = vi.fn();
  const update = async (value: object) => act(async () => mocks.update(JSON.stringify(value)));
  try {
    await act(async () => root.render(<SetupOrchestrationProgress requestId={null}
      preparationMessage="Checking source fields" preparationProgress={0} onComplete={complete} />));
    expect(host.textContent).toContain('Preparing orchestration: Working…');
    expect(host.textContent).not.toContain('0%');
    await act(async () => root.render(<SetupOrchestrationProgress requestId={null}
      preparationMessage="Preparing field mappings 26 of 87: salesterritory" preparationProgress={28} onComplete={complete} />));
    const progressView = host.querySelector('[role="status"]');
    expect(host.textContent).toContain('Preparing orchestration: 28%');
    expect(host.textContent).toContain('Preparing field mappings 26 of 87: salesterritory');
    expect(mocks.emit).not.toHaveBeenCalled();
    await act(async () => root.render(<SetupOrchestrationProgress requestId="request" onComplete={complete} />));
    await update({ requestId: 'request', currentStep: 0, totalSteps: 37, message: 'Discovering resources' });
    expect(host.textContent).toContain('Saving orchestration: Working…');
    expect(host.textContent).toContain('Discovering resources');
    expect(host.querySelector('[role="status"]')).toBe(progressView);
    await update({ requestId: 'other', completed: true, success: true, pipelineMetadataGroupId: 'wrong' });
    expect(complete).not.toHaveBeenCalled();
    await update({ requestId: 'request', currentStep: 12, totalSteps: 37 });
    expect(host.textContent).toContain('32%');
    await act(async () => vi.advanceTimersByTime(5000));
    expect(complete).not.toHaveBeenCalled();
    expect(mocks.emit).toHaveBeenCalledTimes(2);
    await update({ requestId: 'request', completed: true, success: true, pipelineMetadataGroupId: 'group' });
    expect(host.textContent).toContain('Saved — not running: 100%');
    expect(complete).toHaveBeenCalledTimes(1);
    await update({ requestId: 'request', currentStep: 2, totalSteps: 37 });
    expect(host.textContent).toContain('100%');
    await update({ requestId: 'request', completed: true, success: true, pipelineMetadataGroupId: 'group' });
    expect(complete).toHaveBeenCalledTimes(1);
    await act(async () => root.render(<SetupOrchestrationProgress requestId="next" onComplete={complete} />));
    await update({ requestId: 'next', completed: true, success: false, message: 'Save failed' });
    expect(host.textContent).toContain('Save failed');
    expect(host.textContent).not.toContain('100%');
    expect(complete).toHaveBeenLastCalledWith(false, 'Save failed', undefined);
  } finally {
    await act(async () => root.unmount());
    host.remove(); vi.useRealTimers(); vi.unstubAllGlobals();
  }
});

it('recovers saved completion through HTTP when no socket update arrives', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  vi.mocked(sendQuery).mockResolvedValueOnce({ requestId: 'recover', completed: true,
    success: true, pipelineMetadataGroupId: 'saved-group' });
  const host = document.createElement('div');
  const root = createRoot(host);
  const complete = vi.fn();
  try {
    await act(async () => root.render(<SetupOrchestrationProgress requestId="recover" onComplete={complete} />));
    expect(complete).toHaveBeenCalledWith(true, expect.any(String), 'saved-group');
    expect(host.textContent).toContain('100%');
  } finally {
    await act(async () => root.unmount());
    vi.unstubAllGlobals();
  }
});
