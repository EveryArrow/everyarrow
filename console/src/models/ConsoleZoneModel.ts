import { ConsoleZoneObjectModel } from './ConsoleZoneObjectModel';

export interface ConsoleZoneModel {
  id?: number | string;
  zone_type_id?: number;
  zone_name?: string;
  console_id?: number | string;
  console_zone_objects: ConsoleZoneObjectModel[] | [];
}
