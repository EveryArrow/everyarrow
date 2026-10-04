import { beforeEach, expect, it, vi } from 'vitest';
import { sendEvent, sendQuery } from '../../../../hooks/useBackend';
import { loadConfiguration, loadHistory, saveConfiguration } from './service';
import { proposedChanges } from './model';
vi.mock('../../../../hooks/useBackend', () => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));
beforeEach(() => vi.resetAllMocks());
const snapshot = {
  revision: 1,
  loadedRevision: -1,
  managedLoadingEnabled: false,
  rows: [],
};
const unsetSetting = {
  name: 'SWARM_MAX_CONCURRENT_RUNNERS',
  category: 'DITTOE',
  label: 'Concurrency',
  description: '',
  target: 'event-manager',
  activation: 'Restart',
  owner: 'Swarm',
  type: 'integer',
  editable: true,
  secret: false,
  source: 'Existing owner / startup configuration',
  status: 'Existing source',
};

it.each([undefined, null, '', '0', 'false'])(
  'loads and saves nullable values without inventing overrides: %s',
  async (value) => {
    const row =
      value === undefined
        ? unsetSetting
        : { ...unsetSetting, savedValue: value, activeValue: value };
    const response = { body: JSON.stringify({ ...snapshot, rows: [row] }) };
    vi.mocked(sendQuery).mockResolvedValue(response);
    vi.mocked(sendEvent).mockResolvedValue(response);
    const loaded = await loadConfiguration(new AbortController());
    expect(loaded.rows[0]).toEqual({
      ...unsetSetting,
      savedValue: value ?? null,
      activeValue: value ?? null,
    });
    expect(
      proposedChanges(loaded.rows, { [unsetSetting.name]: value ?? null })
    ).toEqual([]);
    expect(
      await saveConfiguration(new AbortController(), 1, [
        { name: unsetSetting.name, value: null },
      ])
    ).toEqual(loaded);
    expect(vi.mocked(sendEvent).mock.calls[0][1].params.changes).toEqual([
      { name: unsetSetting.name, value: null },
    ]);
  }
);

it('loads initial and reset history when null members are omitted', async () => {
  const entry = {
    revision: 1,
    actor: 'fixture-actor',
    at: '2026-09-20T12:00:00Z',
  };
  vi.mocked(sendQuery).mockResolvedValue({
    body: JSON.stringify({
      rows: [
        {
          ...entry,
          changes: [
            { name: 'first', value: '3' },
            { name: 'reset', previous: '3' },
            { name: 'empty', previous: null, value: '' },
          ],
        },
      ],
    }),
  });
  expect(await loadHistory(new AbortController())).toEqual([
    {
      ...entry,
      changes: [
        { name: 'first', previous: null, value: '3' },
        { name: 'reset', previous: '3', value: null },
        { name: 'empty', previous: null, value: '' },
      ],
    },
  ]);
});

it.each([
  { ...unsetSetting, savedValue: 3 },
  { ...unsetSetting, activeValue: false },
  { ...unsetSetting, name: undefined },
  { ...unsetSetting, editable: undefined },
])(
  'still rejects invalid value types and missing required metadata',
  async (row) => {
    vi.mocked(sendQuery).mockResolvedValue({ ...snapshot, rows: [row] });
    await expect(loadConfiguration(new AbortController())).rejects.toThrow();
  }
);
it.each([
  snapshot,
  { body: JSON.stringify(snapshot) },
  { data: JSON.stringify(snapshot) },
])(
  'loads the supported response envelope without dropping values',
  async (response) => {
    vi.mocked(sendQuery).mockResolvedValue(response);
    expect(await loadConfiguration(new AbortController())).toEqual(snapshot);
  }
);
it('validates save/history envelopes without masking denied or malformed results', async () => {
  vi.mocked(sendEvent).mockResolvedValue({ body: JSON.stringify(snapshot) });
  expect(
    await saveConfiguration(new AbortController(), 0, [
      { name: 'flag', value: 'true' },
    ])
  ).toEqual(snapshot);
  vi.mocked(sendQuery).mockResolvedValue({ data: { rows: [] } });
  expect(await loadHistory(new AbortController())).toEqual([]);
  vi.mocked(sendQuery).mockRejectedValue(new Error('Access denied'));
  await expect(loadConfiguration(new AbortController())).rejects.toThrow(
    'Access denied'
  );
  vi.mocked(sendQuery).mockResolvedValue({ body: { rows: [] } });
  await expect(loadConfiguration(new AbortController())).rejects.toThrow();
});
