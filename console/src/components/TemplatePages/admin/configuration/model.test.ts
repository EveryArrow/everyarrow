import { describe, expect, it } from 'vitest';
import {
  consoleConfiguration,
  proposedChanges,
  validateDraft,
  type Setting,
} from './model';

const setting: Setting = {
  name: 'SWARM_MAX_CONCURRENT_RUNNERS',
  category: 'DITTOE',
  label: 'Concurrency',
  description: '',
  target: 'event-manager',
  activation: 'Restart',
  owner: 'Swarm',
  type: 'integer',
  minimum: 1,
  maximum: 1024,
  editable: true,
  secret: false,
  savedValue: '3',
  activeValue: '3',
  source: 'Database',
  status: 'Loaded',
};
describe('Admin drafts', () => {
  it('stages only actual differences and supports resetting an override', () => {
    expect(proposedChanges([setting], { [setting.name]: '3' })).toEqual([]);
    expect(
      proposedChanges([setting], { [setting.name]: null })[0]?.value
    ).toBeNull();
    expect(
      proposedChanges([setting], { [setting.name]: '4' })[0]?.error
    ).toBeNull();
  });
  it('rejects invalid values and disallows secret or owner-managed editing', () => {
    for (const value of ['1.5', '-1', '0', '1025', 'NaN'])
      expect(validateDraft(setting, value)).not.toBeNull();
    expect(validateDraft({ ...setting, secret: true }, '4')).not.toBeNull();
    expect(validateDraft({ ...setting, editable: false }, '4')).not.toBeNull();
    expect(
      validateDraft({ ...setting, type: 'path' }, '/workspace/../outside')
    ).not.toBeNull();
    expect(
      validateDraft(
        { ...setting, type: 'url' },
        'https://user:pass@example.com'
      )
    ).not.toBeNull();
  });
  it('exports only saved non-secret Console values, never other settings or drafts', () => {
    const exported = JSON.parse(
      consoleConfiguration({
        revision: 2,
        loadedRevision: 1,
        managedLoadingEnabled: true,
        rows: [
          setting,
          {
            ...setting,
            name: 'VITE_ENABLE_DEBUG',
            target: 'console',
            savedValue: 'false',
          },
          {
            ...setting,
            name: 'SECRET',
            target: 'console',
            secret: true,
            savedValue: 'fixture',
          },
        ],
      })
    );
    expect(exported).toEqual({
      revision: 2,
      values: { VITE_ENABLE_DEBUG: 'false' },
    });
  });
});
