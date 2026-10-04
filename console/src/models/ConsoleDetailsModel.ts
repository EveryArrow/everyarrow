import { ConsoleModel } from './ConsoleModel';
import { ConsoleZoneModel } from './ConsoleZoneModel';

export interface ConsoleDetailsModel {
  console?: ConsoleModel;
  zones?: ConsoleZoneModel[];
  authorization_audit?: {
    mode: 'audit' | 'enforced';
    enforced: boolean;
    principal_resolved: boolean;
    total_items: number;
    allowed_items: number;
    denied_items: number;
    denied_item_ids: Array<number | string>;
  };
}
