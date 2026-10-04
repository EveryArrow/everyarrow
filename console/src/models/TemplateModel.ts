export interface TemplateModel {
  id?: number;
  name?: string;
  code?: string;
  is_active?: string | number;
  created_by_id?: string;
  created_date?: string;
  last_updated_by_id?: string | null;
  last_updated_date?: string | null;
  required_fields?: string[];
}
