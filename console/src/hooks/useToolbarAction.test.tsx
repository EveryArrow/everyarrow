// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { emitCustomEvent } from 'react-custom-events';
import { expect, it, vi } from 'vitest';
import { useToolbarAction, type ToolbarAction } from './useToolbarAction';

function Binding({ action }: { action: ToolbarAction }) {
  useToolbarAction('selectedGridEdit', action);
  return null;
}

it('guards disabled actions, updates surviving buttons, and disables them on unmount', async () => {
  const host = document.createElement('div');
  const root = createRoot(host);
  const button = document.createElement('button');
  button.dataset.toolbarSignal = 'selectedGridEdit';
  const otherButton = document.createElement('button');
  otherButton.dataset.toolbarSignal = 'otherGridEdit';
  document.body.append(button, otherButton);
  const action = vi.fn();
  try {
    await act(async () => root.render(<Binding action={undefined} />));
    expect(button.disabled).toBe(true);
    expect(otherButton.disabled).toBe(false);
    await act(async () => emitCustomEvent('selectedGridEdit'));
    expect(action).not.toHaveBeenCalled();
    await act(async () => root.render(<Binding action={action} />));
    expect(button.disabled).toBe(false);
    await act(async () => emitCustomEvent('selectedGridEdit'));
    expect(action).toHaveBeenCalledOnce();
    await act(async () => root.render(<Binding action={undefined} />));
    await act(async () => emitCustomEvent('selectedGridEdit'));
    expect(action).toHaveBeenCalledOnce();
    expect(button.disabled).toBe(true);
    await act(async () => root.render(<Binding action={action} />));
  } finally {
    await act(async () => root.unmount());
    expect(button.disabled).toBe(true);
    emitCustomEvent('selectedGridEdit');
    expect(action).toHaveBeenCalledOnce();
    button.remove(); otherButton.remove();
  }
});
