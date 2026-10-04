// @vitest-environment jsdom
import { it, expect, vi } from 'vitest';
vi.mock('../hooks/useBackend', () => ({
  sendEvent: vi.fn(),
  sendQuery: vi.fn(),
}));
import { resetConsoleIdentity } from './resetConsoleIdentity';
import { useConsoleStore } from '../store/consoleStore';
import { useAppStore } from '../store/appStore';
import { useSecurityUsersStore } from '../store/securityUsersStore';
import {
  rememberActiveProject,
  activeProjectId,
} from '../projects/activeProject';

it('clears identity-owned metadata, selections and remembered scopes while retaining only the Console identifier', () => {
  useConsoleStore.setState({
    consoleId: 'console',
    consoleMetadata: {
      zones: [{ zone_name: 'Administrator menu', console_zone_objects: [] }],
    },
    userCMDLoaded: true,
  });
  useAppStore.setState({ currentSelectBoxApp: 'private-resource' });
  useSecurityUsersStore.getState().setSelectedUser({
    principalId: 'old-user',
    isBootstrapPrincipal: false,
    isDeletable: true,
  });
  rememberActiveProject('old-project');
  localStorage.setItem('pipeline-metadata-storage', 'old draft');
  localStorage.setItem('redirect_to', '/projects/old-project');
  resetConsoleIdentity(true);
  expect(useConsoleStore.getState()).toMatchObject({
    consoleId: 'console',
    consoleMetadata: {},
    userCMDLoaded: false,
  });
  expect(useAppStore.getState().currentSelectBoxApp).toBe('');
  expect(useSecurityUsersStore.getState().selectedUser).toBeNull();
  expect(activeProjectId('')).toBeNull();
  expect(localStorage.getItem('pipeline-metadata-storage')).toBeNull();
  expect(localStorage.getItem('redirect_to')).toBeNull();
});
