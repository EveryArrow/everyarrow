import { describe, expect, it } from 'vitest';
import {
  buildFoundrySearch,
  createdFoundrySurface,
  canonicalFoundryProjectId,
  foundryProjectDetailParams,
  foundryProjectListParams,
  isUnconfiguredFoundryProject,
} from './foundryProjectScope';

describe('canonical Foundry project scope', () => {
  it('requires both returned identities before generation', () => {
    expect(createdFoundrySurface({ id: 'project-1', surface_id: 'surface-2' }))
      .toEqual({ projectId: 'project-1', surfaceId: 'surface-2' });
    expect(() => createdFoundrySurface({ id: 'project-1' })).toThrow();
    expect(() => createdFoundrySurface({ surface_id: 'surface-2' })).toThrow();
    expect(() => createdFoundrySurface({ id: 'project-1', surface_id: ' ' })).toThrow();
  });
  it('preserves surface scope on detail and endpoint links, but clears it for creation', () => {
    expect(buildFoundrySearch('detail', 'project-1', null, 'surface-1').get('surface_id')).toBe('surface-1');
    const endpoint = buildFoundrySearch('endpoint', 'project-1', 'endpoint-1', 'surface-2');
    expect(endpoint.get('surface_id')).toBe('surface-2');
    expect(endpoint.get('endpointId')).toBe('endpoint-1');
    expect(buildFoundrySearch('new', 'project-1', null, 'surface-1').has('surface_id')).toBe(false);
  });
  it('keeps lookup identity and authorization scope on one project UUID', () => {
    expect(foundryProjectDetailParams('project-1', 'customer-1')).toEqual({
      id: 'project-1',
      project_id: 'project-1',
      customer_id: 'customer-1',
    });
  });

  it('filters lists only when a platform project is selected', () => {
    expect(foundryProjectListParams('customer-1')).toEqual({
      customer_id: 'customer-1',
    });
    expect(foundryProjectListParams('customer-1', 'project-1')).toEqual({
      customer_id: 'customer-1',
      project_id: 'project-1',
    });
  });

  it('treats platform scope as authoritative over a conflicting legacy route id', () => {
    expect(canonicalFoundryProjectId('project-1', 'project-2')).toBe(
      'project-1'
    );
  });

  it('builds detail and endpoint routes without conflicting project ids', () => {
    expect(buildFoundrySearch('detail', 'project-1').toString()).toBe(
      'view=detail&project_id=project-1&projectId=project-1'
    );
    expect(
      buildFoundrySearch('endpoint', 'project-1', 'endpoint-1').toString()
    ).toBe(
      'view=endpoint&project_id=project-1&projectId=project-1&endpointId=endpoint-1'
    );
  });

  it('preserves selected scope while entering the creation view', () => {
    expect(buildFoundrySearch('new', 'project-1').toString()).toBe(
      'view=new&project_id=project-1'
    );
  });

  it('distinguishes an existing platform project from a configured Foundry project', () => {
    expect(isUnconfiguredFoundryProject('not_configured')).toBe(true);
    expect(isUnconfiguredFoundryProject('ready')).toBe(false);
    expect(isUnconfiguredFoundryProject('generating')).toBe(false);
    expect(isUnconfiguredFoundryProject('created')).toBe(false);
    expect(isUnconfiguredFoundryProject('error')).toBe(false);
    expect(isUnconfiguredFoundryProject(null)).toBe(false);
  });
});
