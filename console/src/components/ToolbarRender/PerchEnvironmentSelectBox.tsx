import { useCallback } from 'react';
import { toast } from 'sonner';
import { SelectBox, type ValueChangedEvent } from '../everyarrow-controls';
import useSWR from 'swr';
import { usePerchStore } from '../../store/perchStore';
import { sendQuery } from '../../hooks/useBackend';
import { unwrapArrayResponse } from '../../utils/unwrapResponse';

interface ToolbarItemProps {
  className?: string;
  text?: string;
}

export function PerchEnvironmentSelectBox({
  className,
  text,
}: ToolbarItemProps) {
  const { currentEnv, updateCurrentEnv } = usePerchStore();

  const { data, isLoading } = useSWR<{ name: string }[]>(
    ['get_environments', {}],
    async ([type, params]) =>
      unwrapArrayResponse<{ name: string }>(
        await sendQuery(null, { type, params }),
        'Loading Perch environments'
      ),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onSuccess: (data) => {
        const firstEnvironment = data[0]?.name;
        if (firstEnvironment) {
          updateCurrentEnv(firstEnvironment);
        }
      },
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );

  const onEnvironmentChange = useCallback(
    ({ value }: ValueChangedEvent<string>) => {
      updateCurrentEnv(value);
    },
    [updateCurrentEnv]
  );

  return (
    <SelectBox
      className={className || ''}
      placeholder={isLoading ? 'Loading deployments' : text || ''}
      dataSource={data ? data.map((item) => item.name) : null}
      value={currentEnv}
      onValueChanged={onEnvironmentChange}
      disabled={isLoading}
    />
  );
}
