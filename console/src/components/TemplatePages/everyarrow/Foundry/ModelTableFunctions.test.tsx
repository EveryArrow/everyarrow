// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { ModelTableFunctions } from './ModelTableFunctions';

it('uses native model columns and keeps hard and soft delete exclusive', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const host = document.createElement('div');
  const root = createRoot(host);
  const change = vi.fn();
  const table = { name: 'items', full_name: 'public.items', schema: 'public', primary_key: ['id'], foreign_keys: [],
    columns: [
      { schema: 'public', table: 'items', name: 'gone', position: 1, type: 'boolean', nullable: false, primary_key: false },
      { schema: 'public', table: 'items', name: 'gone_at', position: 2, type: 'timestamp', nullable: true, primary_key: false },
    ] };
  try {
    await act(async () => root.render(<ModelTableFunctions table={table} config={{ globalFunctions: ['delete'],
      tableFunctionOverrides: {}, onTableFunctionsChange: change }} />));
    expect(host.querySelector('select[aria-label="Deletion boolean column"]')?.textContent).toContain('gone');
    expect(host.querySelector('select[aria-label="Deletion date column"]')?.textContent).toContain('gone_at');
    const hard = Array.from(host.querySelectorAll('label')).find(label => label.textContent === 'Hard Delete')!;
    await act(async () => hard.querySelector('input')!.click());
    expect(change).toHaveBeenCalledWith('public.items', ['hard_delete']);
  } finally { await act(async () => root.unmount()); vi.unstubAllGlobals(); }
});
