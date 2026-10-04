// @vitest-environment jsdom
import { act, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { ServiceOptions } from './ServiceOptions';
import {
  ALL_FUNCTIONS,
  DEFAULT_FUNCTIONS,
  type FunctionType,
} from './functionTypes';
import { configuredTableFunctions } from './softDeleteConfiguration';

it('switches exclusive choices, announces changes and removes inactive soft-delete configuration', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const host = document.createElement('div');
  const root = createRoot(host);
  let current = DEFAULT_FUNCTIONS;
  function Harness() {
    const [selected, setSelected] = useState<FunctionType[]>(DEFAULT_FUNCTIONS);
    current = selected;
    return (
      <ServiceOptions
        available={ALL_FUNCTIONS}
        selected={selected}
        relationships={[]}
        onChange={setSelected}
        softDeleteControls={
          <div data-testid="soft-config">Deletion columns</div>
        }
      />
    );
  }
  const click = async (text: string) => {
    const label = [...host.querySelectorAll('label')].find(
      (item) => item.textContent?.trim() === text
    )!;
    await act(async () => label.querySelector('input')!.click());
  };
  try {
    await act(async () => root.render(<Harness />));
    expect(host.querySelector('[data-testid="soft-config"]')).toBeNull();
    await click('Insert + Update');
    expect(current).toContain('insert');
    expect(current).toContain('update');
    expect(current).not.toContain('upsert');
    expect(host.querySelector('[role="status"]')?.textContent).toContain(
      'Upsert disabled'
    );
    await click('Upsert');
    expect(current).not.toContain('insert');
    expect(current).not.toContain('update');
    await click('Soft Delete');
    expect(current).not.toContain('hard_delete');
    expect(host.querySelector('[data-testid="soft-config"]')).not.toBeNull();
    await click('Hard Delete');
    expect(host.querySelector('[data-testid="soft-config"]')).toBeNull();
    expect(
      configuredTableFunctions('items', current, {
        deleted_column: 'gone',
        deleted_at_column: 'gone_at',
      })
    ).toEqual(current);
    expect(current).toContain('count');
    expect(current).toContain('update_list');
  } finally {
    await act(async () => root.unmount());
    vi.unstubAllGlobals();
  }
});
