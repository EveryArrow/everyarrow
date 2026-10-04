import { describe, expect, it } from 'vitest';
import {
  buildProjectWorkspaceTree,
  DEFAULT_PROJECT_WORKSPACE_CAPABILITIES,
} from './projectWorkspaceTree';

describe('project workspace capability tree', () => {
  it('keeps unimplemented nodes explicitly unavailable and omits Code', () => {
    const nodes = buildProjectWorkspaceTree(
      DEFAULT_PROJECT_WORKSPACE_CAPABILITIES
    );

    expect(nodes.find((node) => node.id === 'overview')?.available).toBe(true);
    expect(nodes.find((node) => node.id === 'connections')?.disabled).toBe(
      true
    );
    expect(nodes.some((node) => node.id === 'code')).toBe(false);
  });

  it('enables a node only through the typed capability contract', () => {
    const nodes = buildProjectWorkspaceTree({
      ...DEFAULT_PROJECT_WORKSPACE_CAPABILITIES,
      connections: true,
      code: true,
    });

    expect(nodes.find((node) => node.id === 'connections')?.disabled).toBe(
      false
    );
    expect(nodes.find((node) => node.id === 'code')).toMatchObject({
      available: true,
      disabled: false,
      tabId: 'code',
    });
  });
});
