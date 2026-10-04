import { toast } from 'sonner';
import useSWR from 'swr';
import { sendQuery } from './useBackend';
import { Field } from '../models/everyarrow/Field';
import { Resource } from '../models/everyarrow/Resource';
import { Server } from '../models/everyarrow/Server';
import { unwrapResourceFieldList } from '../utils/resourcePayload';

const getResourceFields = (resource: Resource | null, server: Server | null) => {
  return useSWR<Field[]>(
    resource && server ? ['get_resource_fields', { resource, server }] : null,
    ([type, params]) =>
      sendQuery(null, { type, params }, 600000).then((res: unknown) => {
        return unwrapResourceFieldList(res);
      }),
    {
      revalidateOnFocus: false,
      revalidateOnReconnect: false,
      onError: (error) => {
        toast.error(error.message);
      },
    }
  );
};

export default getResourceFields;
