import { expect, it } from 'vitest';
import { executionArtifacts } from './executionArtifacts';

it('does not invent paths for historical or unrelated executions', () => {
  for (const details of [undefined, {}, { actor: {} }, { execution_context: {} }]) {
    expect(executionArtifacts(details, 'run', 'project')).toBeNull();
  }
});

it('rejects malformed paths and preserves the stored directory', () => {
  const directory = 'customers/customer/orchestrations/group/group-run/pipelines/pipeline/1234';
  const details = { execution_context: { artifact_directory: directory } };
  expect(executionArtifacts(details, 'run', 'project')?.directory).toBe(directory);
  expect(executionArtifacts(details, undefined, 'project')?.logsUrl).toBeNull();
  expect(executionArtifacts(details, 'run', null)?.logsUrl).toBeNull();
  for (const value of ['/' + directory, '../' + directory, directory.replace('/1234', '/..')]) {
    expect(executionArtifacts({ execution_context: { artifact_directory: value } }, 'run', 'project')).toBeNull();
  }
});
