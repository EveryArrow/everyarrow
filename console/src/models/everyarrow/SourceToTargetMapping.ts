import { Field } from './Field';
import { StageType } from './StageType';

export interface TransformationRule {
  name: string;
  expression: string;
}

export interface SourceToTargetMapping {
  /**
   * Source field.
   */
  sourceField: Field;

  /**
   * Target field.
   */
  targetField: Field;

  transformationRule?: TransformationRule;
  stage?: StageType;
  order?: number;
}
