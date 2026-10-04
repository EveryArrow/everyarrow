import { beforeEach, describe, expect, it, vi } from 'vitest';

const { sendQuery, sendEvent } = vi.hoisted(() => ({
  sendQuery: vi.fn(),
  sendEvent: vi.fn(),
}));

vi.mock('../hooks/useBackend', () => ({ sendQuery, sendEvent }));

import {
  associateProjectConnection,
  copyProjectConnection,
  dissociateProjectConnection,
  listProjectConnections,
} from './projectConnectionService';

const association = {
  id: 'association-1',
  project_id: 'project-1',
  customer_server_id: 7,
  connection_name: 'Warehouse',
  supported_server_id: 3,
  server_name: 'PostgreSQL',
  server_type: 'DATABASE',
  status: 'ACTIVE',
  provenance: 'REUSED',
  created_at: '2026-08-04T00:00:00Z',
  updated_at: '2026-08-04T00:00:00Z',
};

describe('project connection service', () => {
  beforeEach(() => {
    sendQuery.mockReset();
    sendEvent.mockReset();
  });

  it('lists and associates using explicit project identifiers', async () => {
    sendQuery.mockResolvedValue([association]);
    sendEvent.mockResolvedValue(association);

    await expect(listProjectConnections('project-1')).resolves.toEqual([
      association,
    ]);
    await associateProjectConnection('project-1', 7);

    expect(sendQuery).toHaveBeenCalledWith(null, {
      type: 'get_project_connections',
      params: { project_id: 'project-1' },
    });
    expect(sendEvent).toHaveBeenCalledWith(expect.any(AbortController), {
      type: 'associate_project_connection',
      params: { project_id: 'project-1', customer_server_id: 7 },
    });
  });

  it('dissociates only the association and never requests connection deletion', async () => {
    sendEvent.mockResolvedValue({ ...association, status: 'REMOVED' });

    await dissociateProjectConnection(association.id);

    expect(sendEvent).toHaveBeenCalledWith(expect.any(AbortController), {
      type: 'dissociate_project_connection',
      params: { id: association.id },
    });
  });

  it('filters copy payloads to declared replacement fields', async () => {
    sendEvent.mockResolvedValue({ ...association, provenance: 'COPIED' });
    const replacements = {
      password: '  replacement  ',
      untrusted: 'must-not-be-sent',
    };

    await copyProjectConnection({
      projectId: 'project-1',
      sourceCustomerServerId: 7,
      name: '  Warehouse Copy  ',
      replacementProperties: replacements,
      allowedReplacementFields: [{ key: 'password', label: 'Password' }],
    });

    expect(sendEvent).toHaveBeenCalledWith(expect.any(AbortController), {
      type: 'copy_project_connection',
      params: {
        project_id: 'project-1',
        source_customer_server_id: 7,
        name: 'Warehouse Copy',
        replacement_properties: { password: 'replacement' },
      },
    });
    expect(replacements).toEqual({
      password: '  replacement  ',
      untrusted: 'must-not-be-sent',
    });
  });

  it('retains caller input and surfaces a failed copy', async () => {
    sendEvent.mockRejectedValue(new Error('Encryption service unavailable'));
    const replacements = { password: 'replacement' };

    await expect(
      copyProjectConnection({
        projectId: 'project-1',
        sourceCustomerServerId: 7,
        name: 'Warehouse Copy',
        replacementProperties: replacements,
        allowedReplacementFields: [{ key: 'password', label: 'Password' }],
      })
    ).rejects.toThrow('Encryption service unavailable');
    expect(replacements).toEqual({ password: 'replacement' });
  });
});
