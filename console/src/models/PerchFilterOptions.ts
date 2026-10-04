export type PerchFilterOption = {
  value: string;
  label: string;
};

export const PERCH_FILTER_COPY = {
  environment: {
    label: 'Deployment',
    allLabel: 'All deployments',
  },
  application_name: {
    label: 'Application',
    allLabel: 'All applications',
  },
  system_name: {
    label: 'System',
    allLabel: 'All systems',
  },
  start_date: {
    label: 'Started after',
  },
  end_date: {
    label: 'Started before',
  },
} as const;

export function buildPerchFilterOptions(
  values: readonly string[] | null | undefined,
  allLabel: string
): PerchFilterOption[] {
  const uniqueValues = Array.from(
    new Set((values ?? []).filter((value) => value.trim().length > 0))
  ).sort((left, right) => left.localeCompare(right));

  return [
    { value: '', label: allLabel },
    ...uniqueValues.map((value) => ({ value, label: value })),
  ];
}

export function normalizePerchFilterValue(value: unknown): string | null {
  if (typeof value !== 'string' || value === '' || value === 'All') {
    return null;
  }
  return value;
}

export function perchFilterSelectValue(value: string | null): string {
  return value ?? '';
}
