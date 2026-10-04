// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { SWRConfig } from 'swr';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import {
  startResourceDiscovery,
  readResourceDiscovery,
} from '../dittoe/discoveryProgress';
import { useResourceDiscoveryProgress } from './useResourceDiscoveryProgress';

vi.mock('../dittoe/discoveryProgress', () => ({
  startResourceDiscovery: vi.fn(),
  readResourceDiscovery: vi.fn(),
}));
beforeEach(() => {
  vi.resetAllMocks();
  vi.useFakeTimers();
  vi.setSystemTime(10_000);
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
});
afterEach(() => {
  vi.useRealTimers();
  vi.unstubAllGlobals();
});

function harness() {
  const host = document.createElement('div');
  const root = createRoot(host);
  const cache = new Map();
  let value!: ReturnType<typeof useResourceDiscoveryProgress>;
  function Probe({ project }: { project: string | undefined }) {
    value = useResourceDiscoveryProgress(project, 2, 'TARGET', true);
    return <span>{value.progress.message}</span>;
  }
  return {
    value: () => value,
    render: async (project: string | undefined) =>
      act(async () => {
        root.render(
          <SWRConfig value={{ provider: () => cache }}>
            <Probe project={project} />
          </SWRConfig>
        );
      }),
    close: () => act(async () => root.unmount()),
  };
}

it('counts elapsed time before acknowledgement, reports progress, and stops polling at completion', async () => {
  let acknowledge!: (value: { requestId: string; startedAt: number }) => void;
  vi.mocked(startResourceDiscovery).mockImplementation(
    () =>
      new Promise((resolve) => {
        acknowledge = resolve;
      })
  );
  vi.mocked(readResourceDiscovery)
    .mockResolvedValueOnce({
      requestId: 'one',
      completed: false,
      message: 'Reading table metadata: sales.Orders',
      discoveredCount: 12,
      discovery: undefined,
    })
    .mockResolvedValue({
      requestId: 'one',
      completed: true,
      success: true,
      message: 'Resource catalog loaded',
      discoveredCount: 13,
      discovery: undefined,
    });
  const view = harness();
  try {
    await view.render('project');
    await act(async () => {
      await vi.advanceTimersByTimeAsync(3000);
    });
    expect(view.value().progress).toMatchObject({
      message: 'Requesting resource catalog',
      elapsedSeconds: 3,
    });
    await act(async () => acknowledge({ requestId: 'one', startedAt: 10_000 }));
    expect(view.value().progress).toMatchObject({
      message: 'Reading table metadata: sales.Orders',
      discoveredCount: 12,
    });
    await act(async () => {
      await vi.advanceTimersByTimeAsync(1000);
    });
    expect(view.value().isLoading).toBe(false);
    const calls = vi.mocked(readResourceDiscovery).mock.calls.length;
    await act(async () => {
      await vi.advanceTimersByTimeAsync(5000);
    });
    expect(readResourceDiscovery).toHaveBeenCalledTimes(calls);
    expect(startResourceDiscovery).toHaveBeenCalledTimes(1);
  } finally {
    await view.close();
  }
});

it('stops polling on close and starts fresh when reopened', async () => {
  vi.mocked(startResourceDiscovery).mockImplementation(async () => ({
    requestId: crypto.randomUUID(),
    startedAt: Date.now(),
  }));
  vi.mocked(readResourceDiscovery).mockImplementation(async (requestId) => ({
    requestId,
    completed: false,
    message: 'Discovering datasets',
    discoveredCount: 0,
    discovery: undefined,
  }));
  const view = harness();
  try {
    await view.render('project');
    await view.render(undefined);
    const calls = vi.mocked(readResourceDiscovery).mock.calls.length;
    await act(async () => {
      await vi.advanceTimersByTimeAsync(4000);
    });
    expect(readResourceDiscovery).toHaveBeenCalledTimes(calls);
    expect(view.value().isLoading).toBe(false);
    await view.render('project');
    expect(startResourceDiscovery).toHaveBeenCalledTimes(2);
    expect(view.value().progress.elapsedSeconds).toBe(0);
  } finally {
    await view.close();
  }
});

it('does not show an old connection response after context changes', async () => {
  let oldResponse!: (value: { requestId: string; startedAt: number }) => void;
  vi.mocked(startResourceDiscovery)
    .mockImplementationOnce(
      () =>
        new Promise((resolve) => {
          oldResponse = resolve;
        })
    )
    .mockResolvedValue({ requestId: 'new', startedAt: 10_000 });
  vi.mocked(readResourceDiscovery).mockResolvedValue({
    requestId: 'new',
    completed: false,
    message: 'New project',
    discoveredCount: 1,
    discovery: undefined,
  });
  const view = harness();
  try {
    await view.render('old-project');
    await view.render('new-project');
    await act(async () => oldResponse({ requestId: 'old', startedAt: 10_000 }));
    expect(view.value().progress.message).toBe('New project');
    expect(
      vi.mocked(readResourceDiscovery).mock.calls.every(([id]) => id === 'new')
    ).toBe(true);
  } finally {
    await view.close();
  }
});
