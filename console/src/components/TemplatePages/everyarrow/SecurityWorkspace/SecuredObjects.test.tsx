// @vitest-environment jsdom
import { act } from 'react';
import { createRoot } from 'react-dom/client';
import { MemoryRouter } from 'react-router-dom';
import { afterEach, beforeEach, expect, it, vi } from 'vitest';
import SecuredObjects from './SecuredObjects';
import {
  loadSecuredObjects,
  type SecuredObjectsPage,
} from '../../../../services/securedObjects';

vi.mock('../../../../services/securedObjects', async (original) => ({
  ...(await original<typeof import('../../../../services/securedObjects')>()),
  loadSecuredObjects: vi.fn(),
}));
vi.mock('../../../../hooks/useBackend', () => ({ sendQuery: vi.fn() }));
vi.mock('../../../../store/consoleStore', () => ({
  useConsoleStore: (select: (state: { consoleId: string }) => unknown) =>
    select({ consoleId: '00000000-0000-4000-8000-000000000001' }),
}));
const context = vi.hoisted(() => ({ project: null as string | null }));
vi.mock('../../../../projects/useActiveProjectId', () => ({
  useActiveProjectId: () => context.project,
}));
let host: HTMLDivElement;
let root: ReturnType<typeof createRoot>;
const page: SecuredObjectsPage = {
  objectClass: 'console-zone-item',
  consoleId: '00000000-0000-4000-8000-000000000001',
  customerId: '00000000-0000-4000-8000-000000000002',
  projectId: null,
  offset: 0,
  limit: 25,
  hasMore: true,
  rows: [
    {
      id: 'object',
      identity: 'zone.actual',
      name: 'Actual zone',
      owner: 'Console',
      scope: 'console',
      projectId: null,
      active: true,
      protectionMode: 'authenticated',
      protectionBasis: 'No required rows',
      kind: 'ROUTE',
      scalarRequirement: null,
      editPath: '/security/applications',
      details: {},
      requirements: [],
      requirementsTruncated: false,
      roleGrants: [],
      roleGrantsTruncated: false,
    },
  ],
};
const render = () =>
  act(async () =>
    root.render(
      <MemoryRouter>
        <SecuredObjects />
      </MemoryRouter>
    )
  );
const click = async (label: string) => {
  const button = [...host.querySelectorAll('button')].find(
    (node) => node.textContent === label
  );
  expect(button).toBeTruthy();
  await act(async () => button!.click());
};
beforeEach(() => {
  context.project = null;
  vi.clearAllMocks();
  host = document.createElement('div');
  document.body.append(host);
  root = createRoot(host);
  vi.mocked(loadSecuredObjects).mockImplementation(async (query) => ({
    ...page,
    ...{
      objectClass: query.objectClass,
      offset: query.offset,
      projectId: query.project_id,
    },
  }));
});
afterEach(async () => {
  await act(async () => root.unmount());
  host.remove();
});

it('renders two classes and inspection details for an object with no requirement', async () => {
  await render();
  expect(
    [...host.querySelectorAll('[role=tab]')].map((tab) => tab.textContent)
  ).toEqual(['Console Zone Items', 'Registered Events']);
  await click('Actual zone');
  expect(host.textContent).toContain('No explicit capability requirement');
  expect(host.textContent).toContain('Authenticated access');
  expect(host.querySelector('a[href="/security/applications"]')).not.toBeNull();
  expect(host.querySelector('a[href="/security/roles"]')).not.toBeNull();
  expect(host.textContent).not.toContain('Save permissions');
});
it('requests the Registered Events tab and bounded next page', async () => {
  await render();
  const tab = host.querySelector<HTMLButtonElement>('[data-state=inactive]')!;
  await act(async () =>
    tab.dispatchEvent(new MouseEvent('mousedown', { bubbles: true, button: 0 }))
  );
  expect(vi.mocked(loadSecuredObjects).mock.lastCall?.[0].objectClass).toBe(
    'registered-event'
  );
  await click('Next');
  expect(vi.mocked(loadSecuredObjects).mock.lastCall?.[0].offset).toBe(25);
});
it('shows a denied response without retaining prior objects', async () => {
  await render();
  vi.mocked(loadSecuredObjects).mockRejectedValueOnce(
    new Error('Access denied')
  );
  await click('Refresh');
  expect(host.querySelector('[role=alert]')?.textContent).toBe('Access denied');
  expect(host.textContent).not.toContain('Actual zone');
});
it('submits search and protection filters and resets pagination', async () => {
  await render();
  await click('Next');
  const input = host.querySelector('input')!;
  await act(async () => {
    Object.getOwnPropertyDescriptor(
      HTMLInputElement.prototype,
      'value'
    )!.set!.call(input, 'needle');
    input.dispatchEvent(new Event('input', { bubbles: true }));
  });
  await act(async () =>
    host
      .querySelector('form')!
      .dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }))
  );
  expect(vi.mocked(loadSecuredObjects).mock.lastCall?.[0]).toMatchObject({
    search: 'needle',
    offset: 0,
  });
  const select = host.querySelector('select')!;
  await act(async () => {
    select.value = 'unresolved';
    select.dispatchEvent(new Event('change', { bubbles: true }));
  });
  expect(vi.mocked(loadSecuredObjects).mock.lastCall?.[0].protection).toBe(
    'unresolved'
  );
});
it('cancels stale requests when project context changes and ignores late results', async () => {
  let resolveOld!: (value: SecuredObjectsPage) => void;
  vi.mocked(loadSecuredObjects).mockImplementationOnce(
    () =>
      new Promise((resolve) => {
        resolveOld = resolve;
      })
  );
  await render();
  const oldController = vi.mocked(loadSecuredObjects).mock.calls[0][1];
  context.project = '00000000-0000-4000-8000-000000000003';
  await render();
  expect(oldController.signal.aborted).toBe(true);
  expect(vi.mocked(loadSecuredObjects).mock.lastCall?.[0].project_id).toBe(
    context.project
  );
  await act(async () =>
    resolveOld({
      ...page,
      rows: [{ ...page.rows[0], name: 'Stale customer data' }],
    })
  );
  expect(host.textContent).not.toContain('Stale customer data');
});
it('shows registered-event authoring limits and policy provenance in details', async () => {
  vi.mocked(loadSecuredObjects).mockResolvedValue({
    ...page,
    rows: [
      {
        ...page.rows[0],
        protectionBasis: 'Protected by default; SAFE checks declared scope.',
        details: {
          'Authoring owner': 'Foundry generation',
          'Public authoring': 'Unsupported; protected-only',
        },
      },
    ],
  });
  await render();
  await click('Actual zone');
  expect(host.textContent).toContain('Foundry generation');
  expect(host.textContent).toContain('Unsupported; protected-only');
  expect(host.textContent).toContain('SAFE checks declared scope');
});
it('links an associated role grant to the existing role editor', async () => {
  vi.mocked(loadSecuredObjects).mockResolvedValue({
    ...page,
    rows: [
      {
        ...page.rows[0],
        roleGrants: [
          {
            roleId: 'role-1',
            roleName: 'Customer operator',
            capabilityKey: 'inspect',
            scope: 'CUSTOMER',
            customerId: page.customerId,
            consoleId: page.consoleId,
          },
        ],
      },
    ],
  });
  await render();
  await click('Actual zone');
  expect(
    host.querySelector('a[href="/security/roles?role_id=role-1"]')?.textContent
  ).toBe('Customer operator');
});
