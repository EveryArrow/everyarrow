import { describe, expect, it } from 'vitest';
import type { PipelineMetadata } from '../../../../../models/everyarrow/PipelineMetadata';
import {
  validateGeneratedPipelineEndpoints,
  validateOrchestrationEndpointSelection,
} from './orchestrationEndpointIdentity';

const source = { id: 900001, name: 'AdventureWorks PostgreSQL Source' };
const target = { id: 900002, name: 'Demo PostgreSQL Clean Target' };

const pipeline = (sourceId = 900001, targetId = 900002) =>
  ({
    shortName: 'Person pipeline',
    sourceResourceToProcess: {
      server: { id: sourceId, name: source.name },
    },
    targetResourceToProcess: {
      server: { id: targetId, name: target.name },
    },
  }) as PipelineMetadata;

describe('orchestration endpoint identity validation', () => {
  it('accepts generated metadata that matches distinct selected endpoints', () => {
    expect(() =>
      validateGeneratedPipelineEndpoints([pipeline()], source, target)
    ).not.toThrow();
  });

  it('rejects the same selected connection as source and target', () => {
    expect(() =>
      validateOrchestrationEndpointSelection(source, source)
    ).toThrow('Source and target must be different connections');
  });

  it('rejects generated metadata with a stale source connection', () => {
    expect(() =>
      validateGeneratedPipelineEndpoints([pipeline(900002)], source, target)
    ).toThrow('does not use the selected source');
  });

  it('rejects generated metadata with a stale target connection', () => {
    expect(() =>
      validateGeneratedPipelineEndpoints([pipeline(900001, 900003)], source, target)
    ).toThrow('does not use the selected target');
  });

  it('rejects generated metadata whose endpoint name does not match the selected identity', () => {
    const metadata = pipeline();
    metadata.sourceResourceToProcess.server.name =
      'Demo PostgreSQL Clean Target';

    expect(() =>
      validateGeneratedPipelineEndpoints([metadata], source, target)
    ).toThrow('does not use the selected source');
  });
});
