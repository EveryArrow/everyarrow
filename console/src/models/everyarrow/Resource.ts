import { ServerType } from './ServerType';
import { Field } from './Field';
import { Server, ServerTypeDescriptor } from './Server';

export interface Resource {
  /**
   * ID of the resource.
   */
  resourceID: number;

  /**
   * The name of the resource.
   */
  resourceName: string;

  /**
   * The server object where the resource resides.
   */
  server: Server;

  /**
   * The server type
   */
  // Discovery uses a FADS name; legacy metadata supplies a registry descriptor.
  serverType: ServerTypeDescriptor | ServerType;

  /**
   * Properties belonging to the resource.
   */
  resourceProperties: Record<string, string>;

  /**
   * List of fields of the resource.
   */
  fields: Field[];

  strategy: string;
}

/** Read either supported metadata shape without fabricating a registry identity. */
export const resourceServerTypeInfo = (value: Resource['serverType'] | null | undefined): { id: number | null; name: string | null } =>
  typeof value === 'string' ? { id: null, name: value } : value ?? { id: null, name: null };
