import { renderToStaticMarkup } from 'react-dom/server';
import { describe, expect, it, vi } from 'vitest';

const { generateFoundryApi } = vi.hoisted(() => ({
  generateFoundryApi: vi.fn(),
}));

vi.mock('../../../../hooks/useFoundryConsole', () => ({
  generateFoundryApi,
}));

import ProjectFoundryArtifacts from './ProjectFoundryArtifacts';
import ProjectFoundryServices from './ProjectFoundryServices';
import type { FoundryArtifactSummary } from '../../../../projects/projectFoundryArtifacts';

const artifact = (id: string, version: number): FoundryArtifactSummary => ({
  id,
  project_id: 'project-1',
  artifact_type: 'service_registry',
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

describe('project Foundry components', () => {
  it('shows newest immutable versions first without rendering artifact bodies', () => {
    const markup = renderToStaticMarkup(
      <ProjectFoundryArtifacts
        artifacts={[artifact('version-1', 1), artifact('version-3', 3)]}
        loading={false}
        onOpen={vi.fn()}
      />
    );

    expect(markup.indexOf('service registry v3')).toBeLessThan(
      markup.indexOf('service registry v1')
    );
    expect(markup).toContain(
      'Content is loaded only when a version is opened.'
    );
    expect(markup).not.toContain('Version content');
  });

  it('disables generation actions for archived projects', () => {
    const markup = renderToStaticMarkup(
      <ProjectFoundryServices
        project={undefined}
        endpoints={[]}
        loading={false}
        readOnly
        onOpenEndpoint={vi.fn()}
        onRefresh={vi.fn()}
      />
    );

    expect(markup).toContain('Services / Endpoints');
    expect(markup).toContain('Archived projects are read only.');
    expect(markup).toContain('disabled=""');
  });
});
