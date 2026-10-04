import { Resource } from './Resource';
import { ServerType } from './ServerType';

export interface Server {
  /**
   * Unique identifier for the server.
   */
  id: number;

  /**
   * Name for the server.
   */
  name: string;

  /**
   * Type of the server (e.g., Database, API, File, Stream).
   */
  type: ServerType;

  /**
   * Flexible connection details map.
   */
  connectionDetails: Record<string, string>;

  /**
   * Additional properties specific to the server configuration.
   */
  additionalProperties: Record<string, string> | null;
}

export interface ServerTypeDescriptor {
  id: number;
  name: string;
}

export interface ExtendedServer {
  id: number;
  name: string;
  type: ServerTypeDescriptor;
  server_type: string;
  connection_details: Record<string, string>;
  additional_properties: Record<string, string>;
  created_at: string;
  updated_at: string;
  supported_server_id: number;
  resources: Resource[];
}
