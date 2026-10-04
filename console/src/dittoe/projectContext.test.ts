import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import {
  DITTOE_PROJECT_CONTEXT_MESSAGE,
  resolveDittoeProjectId,
} from './projectContext';

const source = (relativePath: string) =>
  readFileSync(fileURLToPath(new URL(relativePath, import.meta.url)), 'utf8');

describe('DITTOE entry-point project context', () => {
  it('prefers explicit parent context and otherwise uses the canonical active project', () => {
    expect(resolveDittoeProjectId(' parent-project ', 'active-project')).toBe(
      'parent-project'
    );
    expect(resolveDittoeProjectId(undefined, ' active-project ')).toBe(
      'active-project'
    );
    expect(resolveDittoeProjectId(undefined, undefined)).toBeNull();
    expect(DITTOE_PROJECT_CONTEXT_MESSAGE).toContain('active project');
  });

  it('propagates project context through every orchestration wizard entry point', () => {
    const orchestrationPage = source(
      '../components/TemplatePages/everyarrow/Orchestrations/index.tsx'
    );
    const projectCatalog = source(
      '../components/TemplatePages/everyarrow/Projects/ProjectOrchestrationsCatalog.tsx'
    );
    expect(orchestrationPage).toContain('resolveDittoeProjectId(');
    expect(
      orchestrationPage.match(/projectId=\{projectId \?\? undefined\}/g)
    ).toHaveLength(2);
    expect(projectCatalog).toContain('projectId={projectId}');
  });

  it('propagates parent or active project context into the pipeline wizard', () => {
    const pipelinesPage = source(
      '../components/TemplatePages/everyarrow/Pipelines/index.tsx'
    );
    const pipelineWizard = source(
      '../components/TemplatePages/everyarrow/Pipelines/pipeline-add-wizard/pipeline-add-wizard.tsx'
    );
    expect(pipelinesPage).toContain(
      'resolveDittoeProjectId(projectId, activeProjectId)'
    );
    expect(pipelinesPage).toContain(
      'projectId={resolvedProjectId ?? undefined}'
    );
    expect(pipelineWizard).not.toContain("searchParams.get('project_id')");
  });

  it('makes DITTOE discovery explicit while legacy shared consumers stay opt-out', () => {
    const orchestrationWizard = source(
      '../components/TemplatePages/everyarrow/Orchestrations/OrchestrationManager/GetStartedWithEveryArrowWizard.tsx'
    );
    const pipelineWizard = source(
      '../components/TemplatePages/everyarrow/Pipelines/pipeline-add-wizard/pipeline-add-wizard.tsx'
    );
    const resources = source('../components/ServerResources.tsx');
    expect(orchestrationWizard).toContain('discoveryMode="dittoe"');
    expect(pipelineWizard).toContain('discoveryMode="dittoe"');
    expect(resources).toContain("discoveryMode === 'dittoe'");
    expect(resources).toContain(
      "useServerResources(discoveryMode === 'legacy' ? server : null)"
    );
    expect(resources).toContain(
      'DITTOE resource discovery requires an active project'
    );
  });
});
