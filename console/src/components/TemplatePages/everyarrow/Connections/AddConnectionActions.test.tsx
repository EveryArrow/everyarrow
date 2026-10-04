import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';
import type { SupportedServer } from '../../../../models/everyarrow/SupportedServer';
import AddConnectionActions from './AddConnectionActions';

vi.mock('../../../../hooks/useBackend', () => ({ sendEvent: vi.fn() }));
vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }));

const supportedServer: SupportedServer = {
  id: 22,
  name: 'PostgreSQL',
  icon: 'SiPostgresql',
  type: 'Database',
  properties: [],
};

const renderActions = (currentStep: number) =>
  renderToStaticMarkup(
    <AddConnectionActions
      currentStep={currentStep}
      finalStep={1}
      isSaving={false}
      serverName="QA source"
      supportedServer={supportedServer}
      serverConnectionDetails={{}}
      onPrevious={() => undefined}
      onNext={() => undefined}
      onSubmit={() => undefined}
    />
  );

describe('AddConnectionActions', () => {
  it('renders all final-step actions in one three-column footer row', () => {
    const markup = renderActions(1);

    expect(markup).toContain('sm:grid-cols-[1fr_auto_1fr]');
    expect(markup).toContain('Previous');
    expect(markup).toContain('Test Connection');
    expect(markup).toContain('Finish');
  });

  it('keeps Test Connection out of the server-selection step', () => {
    const markup = renderActions(0);

    expect(markup).not.toContain('Test Connection');
    expect(markup).toContain('Next');
  });
});
