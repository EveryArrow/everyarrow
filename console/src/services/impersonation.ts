import { axiosClient } from '../hooks/useBackend';
import {
  CONTROL_PATHS,
  parseImpersonationStatus,
} from './impersonationContract';
import type { ImpersonationApi } from './impersonationSession';
import { unwrapResponse } from '../utils/unwrapResponse';

export const impersonationApi: ImpersonationApi = {
  status: async () =>
    parseImpersonationStatus(
      (await axiosClient.post(CONTROL_PATHS.status, {}, { timeout: 15000 }))
        .data
    ),
  start: async (target) =>
    parseImpersonationStatus(
      (
        await axiosClient.post(
          CONTROL_PATHS.start,
          { target_principal_id: target },
          { timeout: 15000 }
        )
      ).data
    ),
  end: async () => {
    const result = unwrapResponse(
      (await axiosClient.post(CONTROL_PATHS.end, {}, { timeout: 15000 })).data
    );
    if (
      !result ||
      typeof result !== 'object' ||
      !('status' in result) ||
      result.status !== 'ended'
    ) {
      throw new Error('End was not confirmed by the server.');
    }
  },
};
