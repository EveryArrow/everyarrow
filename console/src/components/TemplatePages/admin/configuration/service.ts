import { sendEvent, sendQuery } from '../../../../hooks/useBackend';
import { configurationSchema, historySchema } from './model';
import { unwrapResponse } from '../../../../utils/unwrapResponse';

export async function loadConfiguration(controller: AbortController) {
  return configurationSchema.parse(
    unwrapResponse(
      await sendQuery(controller, {
        type: 'get_platform_configuration',
        params: {},
      })
    )
  );
}

export async function saveConfiguration(
  controller: AbortController,
  revision: number,
  changes: Array<{ name: string; value: string | null }>
) {
  return configurationSchema.parse(
    unwrapResponse(
      await sendEvent(controller, {
        type: 'save_platform_configuration',
        params: { revision, changes },
      })
    )
  );
}

export async function loadHistory(controller: AbortController) {
  return historySchema.parse(
    unwrapResponse(
      await sendQuery(controller, {
        type: 'get_platform_configuration_history',
        params: {},
      })
    )
  ).rows;
}
