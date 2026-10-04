// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { expect, it, vi } from 'vitest';
import { latestExecutionsGridConfig, transformLatestExecutions } from './PipelinesLatestExecutionsGrid';

it('renders replacement run cells and returns to the first run without router context', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  try {
    for (const id of ['first', 'second', 'first']) {
      const [row] = transformLatestExecutions([{
        unit_id: id, unit_type: 'job', name: id, application: 'DITTOE', system: 'EveryArrow',
        executions: [{ execution_number: 1, execution_id: id,
          successful: id === 'first', start_at: '2026-09-11T10:00:00Z' }],
      }]);
      await act(async () => root.render(latestExecutionsGridConfig.columns[4].renderCell?.(row, row.last_run)));
      const open = host.querySelector('button');
      expect(open).not.toBeNull();
      await act(async () => open!.click());
      const popup = document.body.querySelector('.fixed')!;
      expect(popup.textContent).toContain(id);
      await act(async () => popup.querySelector<HTMLButtonElement>('[aria-label="Close execution details"]')!.click());
    }
  } finally {
    await act(async () => root.unmount());
    host.remove();
    vi.unstubAllGlobals();
  }
});

it.each([true, false])('keeps complete execution details readable and explicitly closable (success=%s)', async successful => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const host = document.createElement('div');
  document.body.append(host);
  const root = createRoot(host);
  const previousUrl = window.location.href;
  window.history.replaceState(null, '', '/analyze?project_id=project-1');
  const directory = 'customers/customer-1/orchestrations/group-1/run-1/pipelines/pipeline-1/1234';
  const copy = vi.fn().mockResolvedValue(undefined);
  vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText: copy } });
  const exception = 'First line\n' + 'LongException'.repeat(1000) + '\nFinal cause';
  const [row] = transformLatestExecutions([{
    unit_id: 'job-1', parent_unit_id: null, unit_type: 'job', name: 'Demo', application: 'DITTOE', system: 'EveryArrow',
    executions: [{ execution_number: 1, execution_id: 'execution-1', successful, start_at: '2026-09-10T10:00:00Z',
      exception, details: { last: 'Final log entry', execution_context: { artifact_directory: directory } }, messages: ['Last message'], statistics: { count: 1 } }],
  }]);
  try {
    await act(async () => root.render(latestExecutionsGridConfig.columns[4].renderCell?.(row, row.last_run)));
    const open = host.querySelector('button')!;
    await act(async () => open.click());
    const popup = document.body.querySelector('.fixed')!;
    expect(popup.className).toContain('max-h-[calc(100dvh-24px)]');
    expect(popup.className).toContain('overflow-auto');
    expect(popup.firstElementChild?.className).toContain('max-w-[calc(100vw-56px)]');
    expect(popup.textContent).toContain(exception);
    expect(popup.textContent).toContain('Final log entry');
    expect(popup.querySelectorAll('pre')).toHaveLength(3);
    for (const block of popup.querySelectorAll('pre')) expect(block.className).not.toContain('overflow-auto');
    const link = popup.querySelector<HTMLAnchorElement>('a')!;
    const url = new URL(link.href);
    expect(url.searchParams.get('execution_id')).toBe('execution-1');
    expect(url.searchParams.get('metadata_id')).toBe('pipeline-1');
    expect(url.searchParams.get('project_id')).toBe('project-1');
    const copyButton = Array.from(popup.querySelectorAll('button')).find(button => button.textContent === 'Copy path')!;
    await act(async () => copyButton.click());
    expect(copy).toHaveBeenCalledWith(directory);
    expect(popup.textContent).toContain('Path copied');
    const close = popup.querySelector<HTMLButtonElement>('[aria-label="Close execution details"]')!;
    await act(async () => close.click());
    expect(document.body.querySelector('.fixed')).toBeNull();
    expect(document.activeElement).toBe(open);
    await act(async () => open.click());
    await act(async () => document.body.dispatchEvent(new MouseEvent('mousedown', { bubbles: true })));
    expect(document.body.querySelector('.fixed')).toBeNull();
  } finally {
    await act(async () => root.unmount());
    window.history.replaceState(null, '', previousUrl);
    host.remove(); vi.unstubAllGlobals();
  }
});
