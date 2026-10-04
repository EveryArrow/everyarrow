import { DataType } from './DataType';

export interface Field {
  /**
   * Name of the field.
   */
  name: string;

  /**
   * Type of the data contained in the field.
   */
  dataType: DataType;

  /**
   * Whether the field can be null.
   */
  isNullable: boolean;

  description?: string;
  primary_key?: boolean;
  type_name?: string;
  typeName?: string;
  native_type?: string;
  nativeType?: string;
  jdbcTypeName?: string;
  column_size?: number;
  columnSize?: number;
  decimal_digits?: number;
  decimalDigits?: number;
  ordinal_position?: number;
  ordinalPosition?: number;
  default_value?: string | null;
  defaultValue?: string | null;
  is_autoincrement?: boolean;
  isAutoIncrement?: boolean;
  referenced_schema?: string;
  referenced_table?: string;
  referenced_column?: string;
  reference_schema?: string;
  reference_table?: string;
  reference_column?: string;
  foreign_key?: unknown;
  foreignKey?: unknown;
  references?: unknown;
  reference?: unknown;
  [key: string]: unknown;
}
