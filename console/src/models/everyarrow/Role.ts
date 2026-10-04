export interface Role {
  id?: string;
  role_id: string;
  role_name: string;
  role_description: string | null;
  created_at?: string | null;
  updated_at?: string | null;
  console_id?: string | null;
  customer_id?: string | null;
  scope?: string | null;
  scope_target_name?: string | null;
  role_template_id?: string | null;
  template_key?: string | null;
  template_display_name?: string | null;
  template_description?: string | null;
  template_scope?: string | null;
  template_system_managed?: boolean;
  template_ux_visible?: boolean;
  template_assignable_in_ux?: boolean;
  template_mutable_in_ux?: boolean;
  template_max_active_assignments?: number | null;
  is_assignable_in_ux?: boolean;
  is_mutable_in_ux?: boolean;
  is_system_role?: boolean;
  role_origin?: string | null;
  built_in_role_key?: string | null;
  created_by_id?: string | null;
  last_updated_by_id?: string | null;
  last_updated_date?: string | null;
}

export interface RoleTemplate {
  id: string;
  template_key: string;
  display_name: string;
  default_role_name: string;
  scope: string;
  description: string | null;
  system_managed: boolean;
  ux_visible: boolean;
  assignable_in_ux: boolean;
  mutable_in_ux: boolean;
  max_active_assignments: number | null;
  is_active_row: boolean;
}
