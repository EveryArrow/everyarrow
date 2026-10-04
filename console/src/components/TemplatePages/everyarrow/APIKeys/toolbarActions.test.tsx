// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { emitCustomEvent } from 'react-custom-events';
import { beforeEach, expect, it, vi } from 'vitest';
import APIKeys from './APIKeys';
import { sendEvent } from '../../../../hooks/useBackend';
import { confirmAction } from '../../../confirm-action';
import type ApiKeyWithApplication from '../../../../models/ApiKeyWithApplication';

const { mutate, key } = vi.hoisted(() => ({
  mutate: vi.fn(),
  key: { id: 'test-key-id', name: 'Test client', key_prefix: 'prefix-only', source_reference: 'everyarrow:docker-cloud' },
}));
vi.mock('../../../../hooks/useBackend', () => ({ sendEvent: vi.fn() }));
vi.mock('../../../../hooks/useApiKeysGetAllForUser', () => ({ default: () => ({ data: [key], mutate }) }));
vi.mock('../../../confirm-action', () => ({ confirmAction: vi.fn() }));
vi.mock('../../../EADataWindow', () => ({ EADataWindow: ({ onSelectionChange }: { onSelectionChange: (rows: ApiKeyWithApplication[]) => void }) =>
  <button onClick={() => onSelectionChange([key as ApiKeyWithApplication])}>Select test key</button> }));

beforeEach(() => { vi.clearAllMocks(); });

it('opens creation from the API Keys toolbar signal', async () => {
  const host = document.createElement('div'); const root = createRoot(host);
  try {
    await act(async () => root.render(<APIKeys />));
    await act(async () => emitCustomEvent('onApiKeysAddButtonClick'));
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain('Create Docker Cloud Key');
    expect(sendEvent).not.toHaveBeenCalled();
  } finally { await act(async () => root.unmount()); }
});

it('creates through the service contract and copies the full one-time secret', async () => {
  const secret = 'test-only-full-secret-not-the-prefix';
  vi.mocked(sendEvent).mockResolvedValue({ body: { key: secret } });
  const writeText = vi.fn().mockResolvedValue(undefined);
  const clipboard = Object.getOwnPropertyDescriptor(navigator, 'clipboard');
  Object.defineProperty(navigator, 'clipboard', { configurable: true, value: { writeText } });
  const host = document.createElement('div'); const root = createRoot(host);
  const clickDialogButton = async (name: string) => {
    const button = Array.from(document.querySelectorAll<HTMLButtonElement>('[role="dialog"] button')).find((item) => item.textContent === name);
    expect(button).toBeDefined();
    await act(async () => button!.click());
  };
  try {
    await act(async () => root.render(<APIKeys />));
    await act(async () => emitCustomEvent('onApiKeysAddButtonClick'));
    const input = document.querySelector<HTMLInputElement>('[role="dialog"] input')!;
    await act(async () => {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value')!.set!.call(input, ' Test client ');
      input.dispatchEvent(new Event('input', { bubbles: true }));
    });
    await clickDialogButton('Create Key');
    expect(sendEvent).toHaveBeenCalledWith(expect.any(AbortController), {
      type: 'api_key_create', params: { name: 'Test client', source_reference: 'everyarrow:docker-cloud' },
    });
    expect(document.querySelector('[role="dialog"]')?.textContent).toContain(secret);
    await clickDialogButton('Copy');
    expect(writeText).toHaveBeenCalledWith(secret);
    await clickDialogButton('Done');
    expect(document.querySelector('[role="dialog"]')).toBeNull();
    await act(async () => emitCustomEvent('onApiKeysAddButtonClick'));
    expect(document.querySelector('[role="dialog"]')?.textContent).not.toContain(secret);
  } finally {
    await act(async () => root.unmount());
    if (clipboard) Object.defineProperty(navigator, 'clipboard', clipboard);
    else Reflect.deleteProperty(navigator, 'clipboard');
  }
});

it.each([false, true])('deletes the selected key only after confirmation (%s)', async (confirmed) => {
  vi.mocked(confirmAction).mockResolvedValue(confirmed);
  vi.mocked(sendEvent).mockResolvedValue({ body: { success: true } });
  const host = document.createElement('div'); const root = createRoot(host);
  const deleteButton = document.createElement('button');
  try {
    await act(async () => root.render(<APIKeys />));
    await act(async () => emitCustomEvent('onApiKeysDeleteButtonClick_load', { instance: deleteButton }));
    expect(deleteButton.disabled).toBe(true);
    await act(async () => host.querySelector('button')!.click());
    expect(deleteButton.disabled).toBe(false);
    await act(async () => emitCustomEvent('onApiKeysDeleteButtonClick'));
    if (confirmed) {
      expect(sendEvent).toHaveBeenCalledWith(expect.any(AbortController), { type: 'api_key_delete', params: { id: key.id } });
      expect(mutate).toHaveBeenCalledOnce();
      expect(deleteButton.disabled).toBe(true);
    } else {
      expect(sendEvent).not.toHaveBeenCalled();
      expect(mutate).not.toHaveBeenCalled();
      expect(deleteButton.disabled).toBe(false);
    }
  } finally { await act(async () => root.unmount()); }
});

it('retains selection when deletion is rejected by the service', async () => {
  vi.mocked(confirmAction).mockResolvedValue(true);
  vi.mocked(sendEvent).mockResolvedValue({ body: { success: false, message: 'Denied' } });
  const host = document.createElement('div'); const root = createRoot(host);
  const deleteButton = document.createElement('button');
  try {
    await act(async () => root.render(<APIKeys />));
    await act(async () => emitCustomEvent('onApiKeysDeleteButtonClick_load', { instance: deleteButton }));
    await act(async () => host.querySelector('button')!.click());
    await act(async () => emitCustomEvent('onApiKeysDeleteButtonClick'));
    expect(mutate).not.toHaveBeenCalled();
    expect(deleteButton.disabled).toBe(false);
  } finally { await act(async () => root.unmount()); }
});
