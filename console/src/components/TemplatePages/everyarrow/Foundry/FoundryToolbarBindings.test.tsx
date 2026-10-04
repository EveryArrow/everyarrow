// @vitest-environment jsdom
import { act } from 'react-dom/test-utils';
import { createRoot } from 'react-dom/client';
import { afterEach, expect, it, vi } from 'vitest';
import { emitCustomEvent } from 'react-custom-events';
import GridButton from '../../../ToolbarRender/GridButton';
import type { ConsoleZoneObjectModel } from '../../../../models/ConsoleZoneObjectModel';
import { FoundryToolbarBindings } from './FoundryToolbarBindings';

vi.mock('../../../../utils', () => ({ getIcon: () => () => null }));
afterEach(() => { document.body.innerHTML = ''; });

it('binds already-mounted metadata buttons, updates selection, and disables them on leaving Foundry', async () => {
  const toolbar = document.createElement('div');
  const page = document.createElement('div');
  document.body.append(toolbar, page);
  const toolbarRoot = createRoot(toolbar);
  const pageRoot = createRoot(page);
  const first = vi.fn();
  const second = vi.fn();
  const create = vi.fn();
  const remove = vi.fn();
  const download = vi.fn();
  try {
    await act(async () => {
      toolbarRoot.render(<>{['onFoundrySurfaceNew', 'onFoundrySurfaceEdit', 'onFoundrySurfaceDelete', 'onFoundryPostmanDownload'].map(signal =>
        <GridButton key={signal} toolbarItem={{ signal, name: signal } as ConsoleZoneObjectModel} />)}</>);
    });
    await act(async () => { await new Promise(resolve => setTimeout(resolve, 10)); });
    const buttons = Array.from(toolbar.querySelectorAll('button'));
    await act(async () => pageRoot.render(<FoundryToolbarBindings onNew={create} />));
    expect(buttons.map(button => button.disabled)).toEqual([false, true, true, true]);
    await act(async () => buttons[0].click());
    expect(create).toHaveBeenCalledOnce();
    await act(async () => pageRoot.render(<FoundryToolbarBindings onNew={create} onEdit={first} onDelete={remove} onDownload={download} />));
    await act(async () => { buttons[1].click(); buttons[2].click(); buttons[3].click(); });
    expect(first).toHaveBeenCalledOnce();
    expect(remove).toHaveBeenCalledOnce();
    expect(download).toHaveBeenCalledOnce();
    await act(async () => pageRoot.render(<FoundryToolbarBindings onEdit={second} />));
    await act(async () => buttons[1].click());
    expect(first).toHaveBeenCalledOnce();
    expect(second).toHaveBeenCalledOnce();
    await act(async () => pageRoot.unmount());
    expect(buttons.every(button => button.disabled)).toBe(true);
    emitCustomEvent('onFoundrySurfaceEdit');
    expect(second).toHaveBeenCalledOnce();
  } finally { await act(async () => toolbarRoot.unmount()); }
});

it('applies availability when metadata buttons load after the page', async () => {
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  try {
    await act(async () => root.render(<FoundryToolbarBindings />));
    const button = document.createElement('button');
    expect(button.disabled).toBe(false);
    emitCustomEvent('onFoundrySurfaceEdit_load', { instance: button });
    expect(button.disabled).toBe(true);
    const edit = vi.fn();
    await act(async () => root.render(<FoundryToolbarBindings onEdit={edit} />));
    emitCustomEvent('onFoundrySurfaceEdit_load', { instance: button });
    expect(button.disabled).toBe(false);
  } finally { await act(async () => root.unmount()); }
});
