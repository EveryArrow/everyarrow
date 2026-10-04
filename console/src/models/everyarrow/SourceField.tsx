import { Field } from './Field';

export interface SourceField extends Field {
  /**
   * Expression of the field.
   */
  expression: string;
}
