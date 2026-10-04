// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter, Route, Routes } from 'react-router-dom';
import { expect, it, vi } from 'vitest';
import ToolbarRender from './index';
import { useConsoleStore } from '../../store/consoleStore';
import type { ConsoleZoneModel } from '../../models/ConsoleZoneModel';
import { useToolbarAction } from '../../hooks/useToolbarAction';

vi.mock('../../hooks/useBackend', () => ({ default: vi.fn(), useBackend: vi.fn() }));
vi.mock('../../utils/keycloak-auth', () => ({ default: {} }));
vi.mock('../ZoneRender/ZoneWizard', () => ({ default: () => null }));

it.each([
  ['security', 'api-keys', 3],
  ['security', 'api-keys', null],
  ['operations', 'connections', null],
] as const)('renders and dispatches the metadata GridButton on /%s/%s (template %s)', async (module, screen, template) => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  useConsoleStore.setState({ userCMDLoaded: true });
  const action = vi.fn();
  const zones = [
    { zone_type_id: 1, console_zone_objects: [{ id: 'module', embedded_path: module }] },
    { zone_type_id: 2, console_zone_objects: [{ id: 'screen', embedded_path: screen, parent_id: 'module' }] },
    { zone_type_id: 3, console_zone_objects: [{ id: 'insert', embedded_path: screen, parent_id: 'screen',
      component_key_name: 'grid-button', template_type: template, signal: 'testInsert', name: 'Insert', align: 'LEFT',
      target_kind: 'CAPABILITY_ACTION', action_target: 'insert', handler_key: 'testInsert', is_auth_protected: true,
    }] },
  ] as ConsoleZoneModel[];
  function Screen() { useToolbarAction('testInsert', action); return <ToolbarRender zoneMetadata={zones} />; }
  const host = document.createElement('div'); document.body.append(host);
  const root = createRoot(host);
  try {
    await act(async () => root.render(<MemoryRouter initialEntries={[`/${module}/${screen}`]}><Routes>
      <Route path="/:firstNav/:secondNav" element={<Screen />} />
    </Routes></MemoryRouter>));
    const button = host.querySelector<HTMLButtonElement>('button[data-toolbar-signal="testInsert"]');
    expect(button).not.toBeNull();
    expect(button!.disabled).toBe(false);
    await act(async () => button!.click());
    expect(action).toHaveBeenCalledOnce();
  } finally {
    await act(async () => root.unmount()); host.remove(); vi.unstubAllGlobals();
    useConsoleStore.setState({ userCMDLoaded: false });
  }
});
