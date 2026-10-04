import { describe, expect, it, vi } from 'vitest';
import { createAndActivateWizardConnection } from './wizardConnectionActivation';

describe('DITTOE wizard connection activation', () => {
  it.each(['source', 'target'])('activates a new shared %s connection after creation', async () => {
    const calls: string[] = [];
    const activate = vi.fn(() => calls.push('activate'));
    expect(await createAndActivateWizardConnection(async () => {
      calls.push('create');
      return 73;
    }, activate)).toBe(73);
    expect(calls).toEqual(['create', 'activate']);
    expect(activate).toHaveBeenCalledWith(73);
  });
  it('does not activate when creation fails', async () => {
    const activate = vi.fn();
    await expect(createAndActivateWizardConnection(async () => {
      throw new Error('Creation denied');
    }, activate)).rejects.toThrow('Creation denied');
    expect(activate).not.toHaveBeenCalled();
  });
  it('does not activate when creation returns no connection', async () => {
    const activate = vi.fn();
    expect(await createAndActivateWizardConnection(async () => null, activate)).toBeNull();
    expect(activate).not.toHaveBeenCalled();
  });
});
