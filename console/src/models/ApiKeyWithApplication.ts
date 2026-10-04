interface ApiKeyWithApplication {
  id: string;
  principal_id: string;
  console_id?: string | null;
  console_name?: string | null;
  key_prefix?: string | null;
  credential_type?: string | null;
  source_reference?: string | null;
  name: string;
  created_at: string;
  updated_at: string;
  created_by_id: string;
  last_updated_by_id: string;
  is_active_row: boolean;
}

export default ApiKeyWithApplication;
