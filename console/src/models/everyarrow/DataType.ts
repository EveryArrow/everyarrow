export const DATA_TYPE_VALUES = [
  'String',
  'Integer',
  'Double',
  'Decimal',
  'Boolean',
  'Date',
  'DateTime',
  'Time',
  'UUID',
  'TimeWithTimeZone',
  'DateTimeWithTimeZone',
  'JSON',
  'JSONB',
  'Array',
  'Number',
  'Bytes',
  'XML',
] as const;

export type DataType = (typeof DATA_TYPE_VALUES)[number];

const DATA_TYPE_LABELS: Record<DataType, string> = {
  String: 'String',
  Integer: 'Integer',
  Double: 'Double',
  Decimal: 'Decimal',
  Boolean: 'Boolean',
  Date: 'Date',
  DateTime: 'Date and time',
  Time: 'Time',
  UUID: 'UUID',
  TimeWithTimeZone: 'Time with time zone',
  DateTimeWithTimeZone: 'Date and time with time zone',
  JSON: 'JSON',
  JSONB: 'JSONB',
  Array: 'Array',
  Number: 'Number',
  Bytes: 'Bytes',
  XML: 'XML',
};

export const DATA_TYPE_OPTIONS = DATA_TYPE_VALUES.map((value) => ({
  value,
  label: DATA_TYPE_LABELS[value],
}));

export function dataTypeLabel(value: string): string {
  return DATA_TYPE_LABELS[value as DataType] ?? value;
}
