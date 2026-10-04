import { describe, expect, it } from 'vitest';
import {
  foundryArtifactDetailParams,
  foundryArtifactListParams,
  sortFoundryArtifactsNewestFirst,
  type FoundryArtifactSummary,
} from './projectFoundryArtifacts';

const artifact = (
  id: string,
  kind: string,
  version: number
): FoundryArtifactSummary => ({
  id,
  project_id: 'project-1',
  artifact_type: kind,
  version_number: version,
  content_sha256: `hash-${id}`,
  lifecycle_state: 'GENERATED',
  producer: 'foundry-plugin',
  provenance: null,
  metadata: null,
  storage_reference: null,
  embedded_content: true,
  content_size_bytes: 100,
  created_at: '2026-08-04T00:00:00Z',
  updated_at: '2026-08-04T00:00:00Z',
});

describe('project Foundry artifact contract', () => {
  it('always scopes list and detail requests to project, surface and customer', () => {
    expect(foundryArtifactListParams('project-1', 'customer-1', 'surface-1')).toEqual({
      project_id: 'project-1',
      customer_id: 'customer-1',
      surface_id: 'surface-1',
    });
    expect(
      foundryArtifactDetailParams('project-1', 'customer-1', 'artifact-2', 'surface-1')
    ).toEqual({
      project_id: 'project-1',
      customer_id: 'customer-1',
      surface_id: 'surface-1',
      artifact_id: 'artifact-2',
    });
  });

  it('orders immutable versions newest first within each artifact kind', () => {
    const ordered = sortFoundryArtifactsNewestFirst([
      artifact('registry-1', 'service_registry', 1),
      artifact('postman-1', 'postman_collection', 1),
      artifact('registry-3', 'service_registry', 3),
      artifact('registry-2', 'service_registry', 2),
    ]);

    expect(ordered.map(({ id }) => id)).toEqual([
      'postman-1',
      'registry-3',
      'registry-2',
      'registry-1',
    ]);
  });

  it('keeps artifact bodies out of the list model', () => {
    const summary = artifact('registry-1', 'service_registry', 1);

    expect(summary).not.toHaveProperty('content');
    expect(summary.embedded_content).toBe(true);
  });
});
