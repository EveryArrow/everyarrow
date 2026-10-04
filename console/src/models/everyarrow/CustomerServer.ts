import { ServerType } from "./ServerType";

type CustomerServer = {
  id: number;
  name: string;
  type: ServerType;
  server_type: string;
  connection_details: Record<string, string>;
  additional_properties: Record<string, string>;
  updated_at: Date | null;
  created_at: Date;
  supported_server_id: number;
};

export default CustomerServer;