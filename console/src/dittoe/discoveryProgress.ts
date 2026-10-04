import { z } from 'zod';
import { sendQuery } from '../hooks/useBackend';
import { unwrapResponse } from '../utils/unwrapResponse';
import {
  DITTOE_DISCOVERY_CONTRACT_VERSION,
  assertDittoeDiscoveryContext,
  parseDittoeResourceDiscovery,
  type DittoeConnectionRole,
} from './discoveryContract';

export interface DiscoveryProgress {
  message: string;
  discoveredCount: number;
  elapsedSeconds: number;
}

export async function startResourceDiscovery(
  projectId: string,
  customerServerId: number,
  role: DittoeConnectionRole
): Promise<{ requestId: string; startedAt: number }> {
  const requestId = crypto.randomUUID();
  const startedAt = Date.now();
  const response = z.object({ requestId: z.string().uuid() }).parse(
    unwrapResponse(
      await sendQuery(null, {
        type: 'get_dittoe_resource_discovery',
        params: {
          contract_version: DITTOE_DISCOVERY_CONTRACT_VERSION,
          project_id: projectId,
          customer_server_id: customerServerId,
          role,
          operation_request_id: requestId,
        },
      })
    )
  );
  if (response.requestId !== requestId)
    throw new Error('Discovery operation identity mismatch.');
  return { requestId, startedAt };
}

export async function readResourceDiscovery(
  requestId: string,
  customerServerId: number,
  role: DittoeConnectionRole
) {
  const status = z
    .object({
      requestId: z.string().uuid(),
      completed: z.boolean(),
      success: z.boolean().optional(),
      message: z.string(),
      discoveredCount: z.number().int().nonnegative().optional(),
      discovery: z.unknown().optional(),
      interrupted: z.boolean().optional(),
    })
    .parse(
      unwrapResponse(
        await sendQuery(null, {
          type: 'get_dittoe_setup_status',
          params: { request_id: requestId },
        })
      )
    );
  if (status.requestId !== requestId)
    throw new Error('Discovery status identity mismatch.');
  if (status.interrupted || (status.completed && !status.success))
    throw new Error(status.message);
  if (!status.completed && status.discoveredCount === undefined) {
    throw new Error('Discovery status did not report its discovered count.');
  }
  return {
    ...status,
    discovery: status.completed
      ? assertDittoeDiscoveryContext(
          parseDittoeResourceDiscovery(status.discovery),
          customerServerId,
          role
        )
      : undefined,
  };
}
