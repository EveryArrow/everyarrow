// @vitest-environment jsdom
import { act, useState } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { SoftDeleteColumnSelectors } from './SoftDeleteColumnSelectors';

it('retains both explicit selections without choosing columns automatically', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const host = document.createElement('div');
  const root = createRoot(host);
  function Fixture() {
    const [value, setValue] = useState({ deleted_column: '', deleted_at_column: '' });
    return <SoftDeleteColumnSelectors options={{ flags: [{ name: 'gone' }], dates: [{ name: 'gone_at' }] }}
      value={value} onChange={setValue} />;
  }
  try {
    await act(async () => root.render(<Fixture />));
    const selects = host.querySelectorAll('select');
    expect(Array.from(selects).map(select => select.value)).toEqual(['', '']);
    await act(async () => { selects[0].value = 'gone'; selects[0].dispatchEvent(new Event('change', { bubbles: true })); });
    await act(async () => { selects[1].value = 'gone_at'; selects[1].dispatchEvent(new Event('change', { bubbles: true })); });
    expect(Array.from(selects).map(select => select.value)).toEqual(['gone', 'gone_at']);
  } finally {
    await act(async () => root.unmount());
    vi.unstubAllGlobals();
  }
});
