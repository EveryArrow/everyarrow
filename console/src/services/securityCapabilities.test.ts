import { describe, expect, it, vi } from 'vitest';

vi.mock('../hooks/useBackend', () => ({
  sendEvent: vi.fn(),
  sendQuery: vi.fn(),
}));

import {
  CapabilityBundle,
  EffectiveCapability,
  getBundleSelectionState,
  groupEffectiveCapabilities,
  isBundleSelected,
  toggleBundleCapabilities,
} from './securityCapabilities';

const navigationBundle: CapabilityBundle = {
  id: 'bundle-1',
  bundle_key: 'console-navigation',
  display_name: 'Console navigation',
  capability_ids: ['sidebar-projects', 'toolbar-refresh'],
};

describe('security capability bundles', () => {
  it('is selected only when every atomic capability is selected', () => {
    expect(getBundleSelectionState(navigationBundle, new Set())).toBe('none');
    expect(
      getBundleSelectionState(
        navigationBundle,
        new Set(['sidebar-projects'])
      )
    ).toBe('partial');
    expect(
      isBundleSelected(navigationBundle, new Set(['sidebar-projects']))
    ).toBe(false);
    expect(
      isBundleSelected(
        navigationBundle,
        new Set(['sidebar-projects', 'toolbar-refresh'])
      )
    ).toBe(true);
    expect(
      getBundleSelectionState(
        navigationBundle,
        new Set(['sidebar-projects', 'toolbar-refresh'])
      )
    ).toBe('all');
  });

  it('adds and removes all atomic capabilities without disturbing other access', () => {
    const selected = toggleBundleCapabilities(
      new Set(['unrelated-capability']),
      navigationBundle,
      true
    );
    expect(Array.from(selected).sort()).toEqual([
      'sidebar-projects',
      'toolbar-refresh',
      'unrelated-capability',
    ]);

    expect(
      Array.from(
        toggleBundleCapabilities(selected, navigationBundle, false)
      )
    ).toEqual(['unrelated-capability']);
  });
});

describe('effective capability provenance', () => {
  const capability = (overrides: Partial<EffectiveCapability>) =>
    ({
      assignment_id: 'assignment-1',
      principal_id: 'principal-1',
      role_id: 'role-1',
      role_name: 'Operator',
      role_capability_mapping_id: 'mapping-1',
      capability_id: 'sidebar-projects',
      capability_name: 'Projects',
      capability_namespace: 'console.navigation',
      source_secured_object_type_name: 'console_zone_object',
      source_secured_item: 'projects',
      ...overrides,
    }) as EffectiveCapability;

  it('shows one capability with every contributing role and scope', () => {
    const groups = groupEffectiveCapabilities([
      capability({ scope_kind: 'GLOBAL' }),
      capability({
        assignment_id: 'assignment-2',
        role_id: 'role-2',
        role_name: 'Project Operator',
        role_capability_mapping_id: 'mapping-2',
        scope_kind: 'PROJECT',
        project_id: 'project-1',
      }),
    ]);

    expect(groups).toHaveLength(1);
    expect(groups[0].capability.capability_name).toBe('Projects');
    expect(groups[0].grants.map((grant) => grant.role_name)).toEqual([
      'Operator',
      'Project Operator',
    ]);
  });

  it('removes duplicate rows from the same assignment and mapping', () => {
    const grant = capability({ scope_kind: 'GLOBAL' });
    expect(groupEffectiveCapabilities([grant, grant])[0].grants).toHaveLength(
      1
    );
  });
});
