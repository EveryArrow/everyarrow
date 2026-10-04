import { describe, expect, it } from 'vitest';

const wizardSources = import.meta.glob(
  [
    '../components/TemplatePages/everyarrow/Pipelines/pipeline-add-wizard/pipeline-add-wizard.tsx',
    '../components/TemplatePages/everyarrow/Orchestrations/OrchestrationManager/GetStartedWithEveryArrowWizard.tsx',
  ],
  { eager: true, query: '?raw', import: 'default' }
) as Record<string, string>;

describe('DITTOE wizard entry paths', () => {
  it('uses one authoritative draft save without a separate preview request in both wizards', () => {
    expect(Object.values(wizardSources)).toHaveLength(2);
    for (const source of Object.values(wizardSources)) {
      expect(source).toContain('buildDittoeWizardDraft');
      expect(source).not.toContain('previewDittoeWizardDraft');
      expect(source).toContain("type: 'SAVE_STARTED'");
      expect(source).toContain('submitDittoeWizardDraft');
      expect(source).toMatch(/useDittoeResourceDiscovery\(isOpen \? projectId : undefined, targetServerId, 'TARGET', true\)/);
      expect(source).toContain('useAuthorizedSavedConnectionDiscovery');
      expect(source).toContain('projectId={projectId}');
      expect(source).toContain('targetDiscoveryLoading || !!targetDiscoveryError');
      expect(source).not.toContain('createSQLMirrorPipelineMetadataList');
      expect(source).not.toContain('targetSchema');
      expect(source).not.toMatch(/BigQuery|Amazon S3|PostgreSQL/);
      expect(source.match(/createAndActivateWizardConnection/g)).toHaveLength(
        3
      );
    }
  });

  it('resets the pipeline session on close and retries completed-group loading without resubmission', () => {
    const pipelineSource = Object.entries(wizardSources).find(([path]) =>
      path.includes('pipeline-add-wizard.tsx')
    )?.[1];

    expect(pipelineSource).toContain('resetPipelineWizardSession');
    expect(pipelineSource).toContain('onHiding={handleWizardClose}');
    expect(pipelineSource).toContain('Retry opening');
    expect(pipelineSource).toContain('This will not submit setup');
    expect(pipelineSource?.replace(/\s/g, '')).toContain(
      'loadCompletedPipeline(completionRecovery.pipelineMetadataGroupId)'
    );
  });
});

it('routes orchestration dismissals through cleanup and disables discovery while closed', () => {
  const source = Object.entries(wizardSources).find(([path]) => path.includes('GetStartedWithEveryArrowWizard'))![1];
  expect(source).toContain('icon="close" onClick={handleWizardClose}');
  expect(source).toContain('onHiding={handleWizardClose}');
  expect(source).toContain("useDittoeResourceDiscovery(isOpen ? projectId : undefined, targetServerId, 'TARGET', true)");
  expect(source).toContain('if (controller.signal.aborted) return;');
  const cleanup = source.slice(source.indexOf('const handleWizardClose'), source.indexOf('const handleReview'));
  expect(cleanup).toContain('reviewAbort.current?.abort()');
  expect(cleanup).toContain('reset()');
  expect(cleanup).toContain('setCurrentStep(0)');
  expect(cleanup).not.toContain('clearPendingWizardSave');
});
