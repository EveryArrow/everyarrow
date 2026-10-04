interface User {
  principal_id?: string;
  principal_type?: string;
  display_name?: string | null;
  customer_id?: string | null;
  customer_principal_id?: string | null;
  email?: string | null;
  auth_provider?: string | null;
  auth_provider_subject?: string | null;
  job_title?: string | null;
  created_at?: string | null;
  updated_at?: string | null;
  is_active_row?: boolean;
  is_bootstrap_principal?: boolean;
  is_deletable?: boolean;
}

export default User;
