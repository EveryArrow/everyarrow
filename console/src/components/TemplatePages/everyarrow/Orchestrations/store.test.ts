import { afterEach, describe, expect, it } from 'vitest';
import type { Resource } from '../../../../models/everyarrow/Resource';
import { useGetStartedWithEveryArrowWizardStore } from './store';

describe('orchestration wizard connection changes', () => {
  afterEach(() => useGetStartedWithEveryArrowWizardStore.getState().reset());

  it('atomically clears stale resources and mappings when the source changes', () => {
    const state = useGetStartedWithEveryArrowWizardStore.getState();
    state.updateSourceServerResources([
      {
        resourceID: 1,
        resourceName: 'Orders',
        fields: [],
      } as unknown as Resource,
    ]);
    state.updateResourceMappings([
      {
        clientEntryId: '40000000-0000-0000-0000-000000000004',
        sourceResourceKey: 'qualified-key',
        targetCustomerServerId: 93,
        pipelineName: 'Orders pipeline',
        sourceFieldNames: ['OrderID'],
        target: { mode: 'UNSELECTED' },
        fieldMappings: [
          { sourceFieldName: 'OrderID', targetFieldName: 'OrderKey' },
        ],
      },
    ]);

    state.updateSourceServerId(92);

    expect(useGetStartedWithEveryArrowWizardStore.getState()).toMatchObject({
      sourceServerId: 92,
      sourceServerResources: [],
      resourceMappings: [],
    });
  });

  it('preserves stable client and user naming state while changing target connection', () => {
    const state = useGetStartedWithEveryArrowWizardStore.getState();
    const mapping = {
      clientEntryId: '40000000-0000-0000-0000-000000000004',
      sourceResourceKey: 'qualified-key',
      targetCustomerServerId: 93,
      pipelineName: 'User named pipeline',
      sourceFieldNames: ['OrderID'],
      target: { mode: 'UNSELECTED' as const },
      fieldMappings: [
        { sourceFieldName: 'OrderID', targetFieldName: 'OrderKey' },
      ],
    };
    state.updateResourceMappings([mapping]);

    state.updateTargetServerId(93);

    expect(useGetStartedWithEveryArrowWizardStore.getState()).toMatchObject({
      targetServerId: 93,
      resourceMappings: [mapping],
    });
  });
});
