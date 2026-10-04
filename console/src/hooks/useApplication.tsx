import { sendQuery } from './useBackend';
import useSWR from 'swr';
import { useConsoleStore } from '../store/consoleStore';
import { unwrapResponse } from '../utils/unwrapResponse';

export function useApplication() {
  const console_url = useConsoleStore((state) => state.consoleUrl);
  const console_id = useConsoleStore((state) => state.consoleId);

  const {
    isLoading,
    isValidating,
    error,
    data: applications,
  } = useSWR(
    console_url && console_id
      ? ['applications', console_url, console_id]
      : null,
    ([, currentConsole, currentConsoleId]) =>
      getApplications(currentConsole, currentConsoleId),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      shouldRetryOnError: false,
    }
  );

  if (isLoading || isValidating) return { isLoading: true };

  if (error) {
    return { error: true };
  }

  return { data: applications };
}

export async function getApplications(
  currentConsole: string,
  consoleId: string
) {
  const response = await sendQuery(
    null,
    {
      type: 'get_applications',
      params: {
        console_url: currentConsole,
        console_id: consoleId,
        console_zone_object_type_id: 1,
      },
    },
  );

  const applications = unwrapResponse(response);

  if (applications === undefined || applications === null) return [];

  return Array.isArray(applications) ? applications : [];
}
