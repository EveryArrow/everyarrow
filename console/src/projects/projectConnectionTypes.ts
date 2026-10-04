export type ProjectConnectionStatus = 'ACTIVE' | 'REMOVED';
export type ProjectConnectionProvenance = 'REUSED' | 'COPIED';

export interface ProjectConnection {
  id: string;
  project_id: string;
  customer_server_id: number;
  connection_name: string;
  supported_server_id: number;
  server_name: string;
  server_type: string;
  status: ProjectConnectionStatus;
  provenance: ProjectConnectionProvenance;
  source_customer_server_id?: number | null;
  created_at: string;
  updated_at: string;
  dissociated_at?: string | null;
}

export interface CopyReplacementField {
  key: string;
  label: string;
}

export interface CopyProjectConnectionInput {
  projectId: string;
  sourceCustomerServerId: number;
  name: string;
  replacementProperties: Record<string, string>;
  allowedReplacementFields: CopyReplacementField[];
}
