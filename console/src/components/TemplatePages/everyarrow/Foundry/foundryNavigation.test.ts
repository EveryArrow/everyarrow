import { expect, it } from 'vitest';
import source from './index.tsx?raw';

it('reveals mounted generation progress rather than leaving it below the viewport', () => {
  expect(source).toContain('ref={generationProgressRef}');
  expect(source).toContain("scrollIntoView({ block: 'center', behavior: 'smooth' })");
  expect(source).toContain('}, [isGenerating])');
});

it('places service selection before review and keeps credentials only in new connection setup', () => {
  expect(source).toContain("['API surface', 'Connection', 'Tables', 'Services', 'Review & Generate']");
  expect(source).toContain("['API surface', 'Model', 'Runtime Target', 'Materialize', 'Services', 'Review & Generate']");
  expect(source).not.toContain("'Credentials'");
  expect(source).not.toContain('Using existing connection</h2>');
  expect(source).toContain('!usingModelSource && !usingExistingServer && supportedServer && (');
  expect(source).toContain('const resourceStep = usingModelSource ? 3 : 2;');
  expect(source).toContain('const reviewStep = steps.length - 1;');
  expect(source).toContain('onClick={step === reviewStep ? handleGenerate : next}');
});

it('opens configuration directly only after an unconfigured project loads successfully', () => {
  expect(source).toContain('!projectLoading && !projectError && project && isUnconfiguredFoundryProject(project.status)');
  expect(source).toContain('onConfigure();');
  expect(source).not.toContain('Configure surface');
  expect(source).not.toContain('The surface has not reported a configured state yet.');
  expect(source.includes("setSearchParams(buildFoundrySearch('new', id || projectId), { replace: true })")).toBe(true);
  expect(source.includes("setSearchParams(buildFoundrySearch('detail', id, null, surfaceId), { replace: true })")).toBe(true);
});
