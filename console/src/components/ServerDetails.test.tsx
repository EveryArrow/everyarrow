import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';
import { SupportedServer } from '../models/everyarrow/SupportedServer';
import ServerDetails from './ServerDetails';

vi.mock('../hooks/useBackend', () => ({ sendEvent: vi.fn() }));
vi.mock('sonner', () => ({ toast: { error: vi.fn(), success: vi.fn() } }));

const supportedServer: SupportedServer = {
  id: 22,
  name: 'PostgreSQL',
  icon: 'SiPostgresql',
  type: 'Database',
  properties: [],
};

const renderServerDetails = (showTestConnection?: boolean) =>
  renderToStaticMarkup(
    <ServerDetails
      serverName="Marketing"
      supportedServer={supportedServer}
      serverConnectionDetails={{}}
      updateServerName={() => undefined}
      updateServerConnectionDetails={() => undefined}
      {...(showTestConnection !== undefined ? { showTestConnection } : {})}
    />
  );

describe('ServerDetails connection test action', () => {
  it('keeps the shared test action visible by default for existing dialogs', () => {
    expect(renderServerDetails()).toContain('Test Connection');
  });

  it('allows Add Connection to move the action to its fixed footer', () => {
    expect(renderServerDetails(false)).not.toContain('Test Connection');
  });
});
