import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';
import {
  OrchestrationStartNowActions,
  startOrchestrationAndClose,
} from './OrchestrationStartNowActions';

const renderActions = ({
  canStart = true,
  selectedProvider = 'DOCKER' as const,
  providersLoading = false,
  isStarting = false,
} = {}) =>
  renderToStaticMarkup(
    <OrchestrationStartNowActions
      canStart={canStart}
      providers={[
        { provider: 'DOCKER', available: true, default: true },
      ]}
      selectedProvider={selectedProvider}
      providersLoading={providersLoading}
      isStarting={isStarting}
      onProviderChange={vi.fn()}
      onClose={vi.fn()}
      onStart={vi.fn()}
    />
  );

describe('orchestration start-now actions', () => {
  it('offers explicit close and start actions with provider selection', () => {
    const markup = renderActions();

    expect(markup).toContain('Runner provider');
    expect(markup).toContain('DOCKER (default)');
    expect(markup).toContain('Close');
    expect(markup).toContain('Start now');
  });

  it('shows only close when orchestration creation failed', () => {
    const markup = renderActions({ canStart: false });

    expect(markup).toContain('Close');
    expect(markup).not.toContain('Runner provider');
    expect(markup).not.toContain('Start now');
  });

  it('closes only after a successful start', async () => {
    const close = vi.fn();

    await startOrchestrationAndClose(
      vi.fn().mockResolvedValue({ status: 'success' }),
      close
    );
    expect(close).toHaveBeenCalledOnce();

    close.mockReset();
    await expect(
      startOrchestrationAndClose(
        vi.fn().mockRejectedValue(new Error('runner unavailable')),
        close
      )
    ).rejects.toThrow('runner unavailable');
    expect(close).not.toHaveBeenCalled();
  });
});
