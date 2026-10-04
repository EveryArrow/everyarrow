import { describe, expect, it } from 'vitest';
import type { FoundryEndpoint } from '../hooks/useFoundryConsole';
import type { FoundryArtifactSummary } from './projectFoundryArtifacts';
import {
  buildProjectFoundryTreeNodes,
  foundryArtifactNodeId,
  foundryEndpointNodeId,
  parseFoundryArtifactNodeId,
  parseFoundryEndpointNodeId,
} from './projectFoundryTree';

describe('project Foundry tree', () => {
  it('places endpoint and immutable artifact versions under canonical parents', () => {
    const endpoint = {
      id: 'endpoint-1',
      http_method: 'POST',
      route_path: '/orders',
    } as FoundryEndpoint;
    const artifact = {
      id: 'artifact-1',
      artifact_type: 'service_registry',
      version_number: 2,
    } as FoundryArtifactSummary;

    const nodes = buildProjectFoundryTreeNodes([endpoint], [artifact]);

    expect(nodes).toEqual([
      expect.objectContaining({
        id: foundryEndpointNodeId('endpoint-1'),
        parentId: 'services',
      }),
      expect.objectContaining({
        id: foundryArtifactNodeId('artifact-1'),
        parentId: 'artifacts',
        label: 'service registry v2',
      }),
    ]);
  });

  it('round trips typed deep-link node identifiers', () => {
    expect(
      parseFoundryEndpointNodeId(foundryEndpointNodeId('endpoint-1'))
    ).toBe('endpoint-1');
    expect(
      parseFoundryArtifactNodeId(foundryArtifactNodeId('artifact-1'))
    ).toBe('artifact-1');
  });
});
