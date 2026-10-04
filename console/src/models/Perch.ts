export type PerchGlobalFilters = {
  environment: string | null;
  system_name: string | null;
  application_name: string | null;
  start_time: Date | null;
  end_time: Date | null;
  hide_internal_traffic: boolean;
};

export type FilterSettings = {
  environment: string | null;
  application_name: string | null;
  system_name: string | null;
  start_date: Date | string | null;
  end_date: Date | string | null;
  hide_internal_traffic: boolean;
};
