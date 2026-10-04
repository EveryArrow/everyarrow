export type ConsoleZoneObjectCapabilityKind = 'navigation' | 'operation-check';

export interface ConsoleZoneObjectCapability {
  kind: ConsoleZoneObjectCapabilityKind;
  serviceType?: string;
  defaultParams?: Record<string, unknown>;
}

export interface ConsoleCapabilityRequirement {
  capability_key: string;
  requirement_kind: string;
  authorization_effect: string;
  is_required: boolean;
  allowed: boolean;
}

export interface ConsoleAuthorizationAudit {
  mode: 'audit' | 'enforced';
  enforced: boolean;
  allowed: boolean;
  required_count: number;
}

export interface ConsoleZoneObjectModel {
  zone_kind?: string;
  id?: number | string;
  name?: string;
  navigation_subtitle?: string | null;
  description?: string | null;
  created_at?: string | null;
  updated_at?: string | null;
  embedded_path?: string | null;
  ui_filter_label?: string | null;
  ui_icon?: string | null;
  menu_order?: number | null;
  template_type?: number | null;
  console_secured_object_type_id?: number | null;
  app_id?: number | null;
  created_by_id?: string;
  last_updated_by_id?: string;
  last_updated_date?: string;
  component_key_name?: string | null;
  signal?: string | null;
  route_path?: string | null;
  route_aliases?: string[];
  route_key?: string | null;
  target_kind?:
    | 'ROUTE'
    | 'CAPABILITY_ACTION'
    | 'CLIENT_COMPONENT'
    | string
    | null;
  action_target?: string | null;
  handler_key?: string | null;
  parent_id?: number | string | null;
  align?: string | null;
  is_auth_protected?: boolean;
  layout_override?: {
    hasNav1: boolean;
    hasNav2: boolean;
    hasToolbar: boolean;
    hasFooter: boolean;
  };
  onboarding_required?: boolean;
  route_override?: string | null;
  active_search_params?: Record<string, string> | null;
  capability?: ConsoleZoneObjectCapability;
  capability_key?: string | null;
  capability_requirements?: ConsoleCapabilityRequirement[];
  authorization_audit?: ConsoleAuthorizationAudit;
  surfaces?: ConsolePluginSurfaceId[];
}

export type ConsolePluginSurfaceId =
  | 'everyarrow-public'
  | 'everyarrow-internal';
