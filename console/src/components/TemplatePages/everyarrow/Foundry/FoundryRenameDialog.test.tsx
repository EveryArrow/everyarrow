// @vitest-environment jsdom
import { act } from 'react';
import { createRoot, type Root } from 'react-dom/client';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import { FoundryRenameDialog } from './FoundryRenameDialog';
import { previewFoundryRename, confirmFoundryRename } from './foundryRename';
vi.mock('./foundryRename', () => ({ previewFoundryRename: vi.fn(), confirmFoundryRename: vi.fn() }));
let root: Root | undefined;
let host: HTMLDivElement;
beforeEach(() => { vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT',true); vi.clearAllMocks(); });
afterEach(async () => { await act(async () => root?.unmount()); root=undefined;host?.remove();vi.unstubAllGlobals(); });
const preview={name:'Commerce',old_name:'Sales',route_changes:[{method:'GET',old_url:'/demo/sales/customer',new_url:'/demo/commerce/customer'}]};
async function open() {
  const onClose=vi.fn(),onSaved=vi.fn();
  host=document.createElement('div');document.body.append(host);root=createRoot(host);
  await act(async () => root?.render(<FoundryRenameDialog target={{projectId:'p',surfaceId:'s',name:'Sales'}} onClose={onClose} onSaved={onSaved} />));
  const input=document.querySelector('input')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value')!.set!.call(input,'Commerce');
    input.dispatchEvent(new Event('input',{bubbles:true}));
  });
  return {onClose,onSaved};
}
async function click(label:string) {
  const button=[...document.querySelectorAll('button')].find(item=>item.textContent===label)!;
  await act(async () => button.click());
}
it('focuses and highlights No, shows exact routes, and cancels without mutation',async () => {
  vi.mocked(previewFoundryRename).mockResolvedValue(preview);
  const {onClose,onSaved}=await open();
  await click('Review change');
  expect(document.body.textContent).toContain('/demo/sales/customer');
  expect(document.body.textContent).toContain('/demo/commerce/customer');
  expect(document.activeElement?.textContent).toBe('No');
  expect(document.activeElement?.className).toContain('bg-primary');
  expect(document.activeElement?.className).toContain('text-white');
  await click('No');
  expect(onClose).toHaveBeenCalledOnce();expect(onSaved).not.toHaveBeenCalled();
  expect(confirmFoundryRename).not.toHaveBeenCalled();
});
it('sends the reviewed contract only on Yes',async () => {
  vi.mocked(previewFoundryRename).mockResolvedValue(preview);
  vi.mocked(confirmFoundryRename).mockResolvedValue();
  const {onSaved}=await open();await click('Review change');await click('Yes');
  expect(confirmFoundryRename).toHaveBeenCalledWith({projectId:'p',surfaceId:'s',name:'Sales'},preview,'');
  expect(onSaved).toHaveBeenCalledOnce();
});
it('blocks a collision without offering Yes',async () => {
  vi.mocked(previewFoundryRename).mockRejectedValue(new Error('Name conflicts with an existing route.'));
  await open();await click('Review change');
  expect(document.querySelector('[role="alert"]')?.textContent).toContain('conflicts');
  expect([...document.querySelectorAll('button')].some(button=>button.textContent==='Yes')).toBe(false);
  expect(confirmFoundryRename).not.toHaveBeenCalled();
});

it('allows a description-only edit', async () => {
  host=document.createElement('div');document.body.append(host);root=createRoot(host);
  vi.mocked(previewFoundryRename).mockResolvedValue({ name:'Sales',old_name:'Sales',route_changes:[] });
  vi.mocked(confirmFoundryRename).mockResolvedValue();
  await act(async () => root?.render(<FoundryRenameDialog target={{projectId:'p',surfaceId:'s',name:'Sales',description:'Old'}} onClose={vi.fn()} onSaved={vi.fn()} />));
  const input=document.querySelector('textarea')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(HTMLTextAreaElement.prototype,'value')!.set!.call(input,'Customer API');
    input.dispatchEvent(new Event('input',{bubbles:true}));
  });
  const review=[...document.querySelectorAll('button')].find(button=>button.textContent==='Review change')!;
  expect(review.disabled).toBe(false);
  await click('Review change'); await click('Yes');
  expect(confirmFoundryRename).toHaveBeenCalledWith(expect.objectContaining({surfaceId:'s'}),expect.objectContaining({name:'Sales'}),'Customer API');
});
