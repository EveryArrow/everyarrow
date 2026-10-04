// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { createMemoryRouter, RouterProvider } from 'react-router-dom';
import { afterEach, expect, it, vi } from 'vitest';
import { useActiveProjectId } from './useActiveProjectId';
import { useWarnBeforeLeaving } from './useWarnBeforeLeaving';
import { rememberActiveProject } from './activeProject';

afterEach(() => {
  sessionStorage.clear();
  vi.unstubAllGlobals();
});
it('tracks query changes, precedence, browser back and remembered selection through one context', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  const seen: Array<string | null> = [];
  function Probe() {
    const id = useActiveProjectId();
    seen.push(id);
    return <span>{id}</span>;
  }
  const router = createMemoryRouter([{ path: '*', element: <Probe /> }], {
    initialEntries: ['/pipelines?project_id=A'],
  });
  const host = document.createElement('div');
  const root = createRoot(host);
  try {
    await act(async () => root.render(<RouterProvider router={router} />));
    expect(host.textContent).toBe('A');
    seen.length = 0;
    await act(async () => {
      await router.navigate('/pipelines?project_id=B&projectId=wrong');
    });
    expect(host.textContent).toBe('B');
    expect(seen.every((id) => id === 'B')).toBe(true);
    await act(async () => {
      await router.navigate(-1);
    });
    expect(host.textContent).toBe('A');
    await act(async () => {
      await router.navigate('/projects');
    });
    await act(async () => rememberActiveProject('C'));
    expect(host.textContent).toBe('C');
  } finally {
    await act(async () => root.unmount());
  }
});

it('warns only while the owning screen has unsaved work and cleans up on unmount', async () => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true);
  function Probe({ dirty }: { dirty: boolean }) {
    useWarnBeforeLeaving(dirty);
    return null;
  }
  const root = createRoot(document.createElement('div'));
  const leaving = () =>
    window.dispatchEvent(new Event('beforeunload', { cancelable: true }));
  try {
    await act(async () => root.render(<Probe dirty={false} />));
    expect(leaving()).toBe(true);
    await act(async () => root.render(<Probe dirty />));
    expect(leaving()).toBe(false);
    await act(async () => root.render(<Probe dirty={false} />));
    expect(leaving()).toBe(true);
    await act(async () => root.render(<Probe dirty />));
  } finally {
    await act(async () => root.unmount());
  }
  expect(leaving()).toBe(true);
});
