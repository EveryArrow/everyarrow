// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import SelectServer from './SelectServer';

const fixture = vi.hoisted(() => ({
  associate: vi.fn(), refresh: vi.fn(), error: vi.fn(), active: false,
}));
vi.mock('../hooks/useCustomerServers', () => ({ default: () => ({ data: [{ id: 7, name: 'Target', supported_server_id: 1, connection_details: {} }] }) }));
vi.mock('../hooks/useSupportedServers', () => ({ default: () => ({ data: [{ id: 1, name: 'BigQuery', type: 'Database' }] }) }));
vi.mock('../hooks/useConnectionHealth', () => ({ useConnectionHealth: () => ({ connectionHealthById: {}, sortCustomerServers: (servers: unknown) => servers }) }));
vi.mock('../projects/useProjectConnections', () => ({ useProjectConnections: () => ({ data: fixture.active ? [{ project_id: 'p1', customer_server_id: 7, status: 'ACTIVE' }] : [], mutate: fixture.refresh }) }));
vi.mock('../projects/projectConnectionService', () => ({ associateProjectConnection: fixture.associate }));
vi.mock('sonner', () => ({ toast: { error: fixture.error } }));
vi.mock('./SupportedServers', () => ({ default: () => null }));
vi.mock('./everyarrow-controls', () => ({ SelectBox: ({ onValueChanged, disabled }: { onValueChanged: (event: { value: number }) => void; disabled: boolean }) => <button disabled={disabled} onClick={() => onValueChanged({ value: 7 })}>Select target</button> }));

describe('project-scoped saved connections', () => {
  beforeEach(() => {
    fixture.active = false;
    fixture.associate.mockReset().mockResolvedValue({ project_id: 'p1', customer_server_id: 7, status: 'ACTIVE' });
    fixture.refresh.mockReset().mockResolvedValue([]);
    fixture.error.mockReset();
  });
  const mount = async (projectId: string | undefined = "p1") => {
    const host = document.createElement('div');
    document.body.append(host);
    const root = createRoot(host);
    const selected = vi.fn();
    await act(async () => root.render(<SelectServer projectId={projectId} useAuthorizedSavedConnectionDiscovery
      supportedServer={null} serverConnectionDetails={{}} serverId={null} serverName={null}
      updateSupportedServer={vi.fn()} updateServerConnectionDetails={vi.fn()} updateServerId={selected}
      updateServerName={vi.fn()} updateUsingExistingServer={vi.fn()} updateServerTested={vi.fn()} />));
    const click = async (text: string) => {
      const button = [...host.querySelectorAll('button')].find((item) => item.textContent === text);
      expect(button).toBeDefined();
      await act(async () => button!.click());
    };
    return { host, selected, click, dispose: async () => { await act(async () => root.unmount()); host.remove(); } };
  };
  it('activates a shared connection without an association request', async () => {
    fixture.associate.mockRejectedValue(new Error('Association service unavailable'));
    const ui = await mount();
    try {
      await ui.click('Select target');
      expect(ui.selected).toHaveBeenCalledWith(7);
      expect(fixture.associate).not.toHaveBeenCalled();
      expect(ui.host.textContent).not.toContain('Use connection in this project');
    } finally { await ui.dispose(); }
  });
  it('still requires a project for authorized resource discovery', async () => {
    const ui = await mount('');
    try {
      await ui.click('Select target');
      expect(ui.selected).not.toHaveBeenCalled();
    } finally { await ui.dispose(); }
  });
});
