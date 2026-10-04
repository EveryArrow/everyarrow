import { afterEach, describe, expect, it } from 'vitest';
import type { Resource } from '../../../../../models/everyarrow/Resource';
import type { SupportedServer } from '../../../../../models/everyarrow/SupportedServer';
import { usePipelineAddWizardStore } from './store';

const selectedResource = {
  resourceID: 1,
  resourceName: 'Orders',
  fields: [],
} as unknown as Resource;
const connector = (id: number) =>
  ({ id, name: `Connector ${id}` }) as SupportedServer;

describe('pipeline add wizard connection changes', () => {
  afterEach(() => usePipelineAddWizardStore.getState().reset());

  it('clears stale source selections when the authorized connection changes', () => {
    const state = usePipelineAddWizardStore.getState();
    state.updateSourceServerResources([selectedResource]);
    state.updateSourceServerId(91);
    expect(usePipelineAddWizardStore.getState().sourceServerResources).toEqual(
      []
    );
  });

  it('clears stale target selections when the connector changes', () => {
    const state = usePipelineAddWizardStore.getState();
    state.updateTargetSupportedServer(connector(1));
    state.updateTargetServerResources([selectedResource]);
    state.updateTargetSupportedServer(connector(2));
    expect(usePipelineAddWizardStore.getState().targetServerResources).toEqual(
      []
    );
  });
});
