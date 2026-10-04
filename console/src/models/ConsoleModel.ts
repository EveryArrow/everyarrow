export interface ConsoleModel {
  id?: number | string;
  console_name?: string;
  customer_id?: string;
  is_active?: string | number;
  created_by_id?: string;
  created_date?: string;
  last_updated_by_id?: string | null;
  last_updated_date?: string | null;
  console_url?: string;
  login_type?: string | number;
  console_uuid?: string;
  slug?: string;
  base_path?: string;
  default_route_path?: string;
  console_key?: string;
  ui_repository_url?: string;
}
