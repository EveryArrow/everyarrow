import { ServerType } from "./ServerType";

export interface SupportedServerProperty {
    id: number;
    supported_server_id: number;
    property_key: string;
    display_name: string;
    default_value: string | null;
    is_required: boolean;
    order_id: number | null;
    is_protected: boolean;
}

export interface SupportedServer {
    id: number;
    name: string;
    icon: string;
    type: ServerType;
    properties: SupportedServerProperty[];
}
