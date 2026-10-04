// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { CustomPopup } from './CustomPopup';

it('opts into viewport scrolling without truncating execution details', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const host = document.createElement('div');
  const target = document.createElement('button');
  document.body.append(host, target);
  const root = createRoot(host);
  const close = vi.fn();
  const details = 'Long exception '.repeat(1000);
  try {
    await act(async () => root.render(
      <CustomPopup visible onClose={close} targetRef={{ current: target }} scrollable>
        <p>{details}</p><p>Last log entry</p>
      </CustomPopup>
    ));
    const popup = document.body.querySelector('.fixed') as HTMLElement;
    expect(popup.className).toContain('max-h-[calc(100dvh-24px)]');
    expect(popup.className).toContain('overflow-auto');
    expect(popup.tabIndex).toBe(0);
    expect(popup.textContent).toContain(details);
    expect(popup.textContent).toContain('Last log entry');
    await act(async () => popup.dispatchEvent(new MouseEvent('mousedown', { bubbles: true })));
    expect(close).not.toHaveBeenCalled();
    await act(async () => document.body.dispatchEvent(new MouseEvent('mousedown', { bubbles: true })));
    expect(close).toHaveBeenCalledOnce();
  } finally {
    await act(async () => root.unmount());
    host.remove(); target.remove(); vi.unstubAllGlobals();
  }
});
