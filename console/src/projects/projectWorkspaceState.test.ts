import { describe, expect, it } from 'vitest';
import {
  focusProjectWorkspaceNode,
  focusProjectWorkspaceTab,
  parseProjectWorkspaceState,
  serializeProjectWorkspaceState,
  selectProjectWorkspaceSurface,
} from './projectWorkspaceState';
import type { ProjectWorkspaceNodeId } from './types';

const available = new Set<ProjectWorkspaceNodeId>([
  'overview',
  'connections',
  'runs',
]);

describe('project workspace URL state', () => {
  it('restores valid selected node and open tabs from a direct link', () => {
    expect(
      parseProjectWorkspaceState(
        '?node=runs&tabs=overview,connections,runs&active_tab=runs',
        available
      )
    ).toEqual({
      selectedNodeId: 'runs',
      openTabIds: ['overview', 'connections', 'runs'],
      activeTabId: 'runs',
    });
  });

  it('falls back safely when a node is unavailable', () => {
    expect(
      parseProjectWorkspaceState(
        '?node=code&tabs=code,overview&active_tab=code',
        available
      )
    ).toEqual({
      selectedNodeId: 'overview',
      openTabIds: ['overview'],
      activeTabId: 'overview',
    });
  });

  it('restores typed orchestration and pipeline deep links', () => {
    const projectNodes = new Set<ProjectWorkspaceNodeId>([
      'overview',
      'orchestration:group-1',
      'pipeline:group-1:pipeline-1',
    ]);

    expect(
      parseProjectWorkspaceState(
        '?node=pipeline%3Agroup-1%3Apipeline-1&tabs=overview%2Corchestration%3Aignored%2Corchestration%3Agroup-1%2Cpipeline%3Agroup-1%3Apipeline-1&active_tab=pipeline%3Agroup-1%3Apipeline-1',
        projectNodes
      )
    ).toEqual({
      selectedNodeId: 'pipeline:group-1:pipeline-1',
      openTabIds: [
        'overview',
        'orchestration:group-1',
        'pipeline:group-1:pipeline-1',
      ],
      activeTabId: 'pipeline:group-1:pipeline-1',
    });
  });

  it('restores typed Foundry endpoint and artifact deep links', () => {
    const projectNodes = new Set<ProjectWorkspaceNodeId>([
      'overview',
      'services',
      'foundry-endpoint:endpoint-1',
      'foundry-artifact:artifact-2',
    ]);

    expect(
      parseProjectWorkspaceState(
        '?node=foundry-artifact%3Aartifact-2&tabs=overview%2Cservices%2Cfoundry-endpoint%3Aendpoint-1%2Cfoundry-artifact%3Aartifact-2&active_tab=foundry-artifact%3Aartifact-2',
        projectNodes
      )
    ).toEqual({
      selectedNodeId: 'foundry-artifact:artifact-2',
      openTabIds: [
        'overview',
        'services',
        'foundry-endpoint:endpoint-1',
        'foundry-artifact:artifact-2',
      ],
      activeTabId: 'foundry-artifact:artifact-2',
    });
  });

  it('deduplicates tabs when focusing a node and serializes browser state', () => {
    const original = parseProjectWorkspaceState(
      '?node=connections&tabs=overview,connections&active_tab=connections',
      available
    );
    const focused = focusProjectWorkspaceNode(original, 'connections');

    expect(focused.openTabIds).toEqual(['overview', 'connections']);
    expect(serializeProjectWorkspaceState(focused)).toBe(
      'node=connections&tabs=overview%2Cconnections&active_tab=connections'
    );
    expect(focusProjectWorkspaceTab(focused, 'overview').activeTabId).toBe(
      'overview'
    );
  });

  it('preserves typed view-specific parameters in workspace links', () => {
    expect(
      serializeProjectWorkspaceState(
        {
          selectedNodeId: 'logs',
          openTabIds: ['overview', 'runs', 'logs'],
          activeTabId: 'logs',
        },
        '?execution_id=execution-1'
      )
    ).toBe(
      'execution_id=execution-1&node=logs&tabs=overview%2Cruns%2Clogs&active_tab=logs'
    );
  });
});


describe('surface switching', () => {
  it('closes old surface details, focuses services, and preserves project tabs', () => {
    const search = selectProjectWorkspaceSurface({
      selectedNodeId: 'foundry-artifact:old',
      activeTabId: 'foundry-artifact:old',
      openTabIds: ['overview', 'runs', 'foundry-endpoint:old', 'foundry-artifact:old'],
    }, '?surface_id=old&project_id=project-1', 'new');
    const params = new URLSearchParams(search);
    expect(params.get('surface_id')).toBe('new');
    expect(params.get('project_id')).toBe('project-1');
    expect(parseProjectWorkspaceState(search, new Set(['overview', 'runs', 'services']))).toEqual({
      selectedNodeId: 'services', activeTabId: 'services', openTabIds: ['overview', 'runs', 'services'],
    });
    expect(search).not.toContain('old');
  });
});
