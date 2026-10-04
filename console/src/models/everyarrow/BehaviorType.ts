import { StageType } from './StageType';

export const BEHAVIOR_TYPE_VALUES = [
  'Formatting',
  'SourceRetrieval',
  'TargetInsertUpdate',
  'Transformation',
  'Encryption',
  'Logging',
  'Instrumentation',
  'lineageTracking',
  'KeyGeneration',
  'Masking',
  'Deduplication',
  'SchemaEvolution',
  'Retry',
  'SchemaValidation',
  'DQRuleChecks',
  'Archive',
  'MicroBatch',
  'DataScienceAlgorithms',
  'CustomCode',
  'Compression',
  'ExternalWidget',
  'Cache',
] as const;

export type BehaviorType = (typeof BEHAVIOR_TYPE_VALUES)[number];

const BEHAVIOR_TYPE_LABELS: Record<BehaviorType, string> = {
  Formatting: 'Formatting',
  SourceRetrieval: 'Source retrieval',
  TargetInsertUpdate: 'Target insert or update',
  Transformation: 'Transformation',
  Encryption: 'Encryption',
  Logging: 'Logging',
  Instrumentation: 'Instrumentation',
  lineageTracking: 'Lineage tracking',
  KeyGeneration: 'Key generation',
  Masking: 'Masking',
  Deduplication: 'Deduplication',
  SchemaEvolution: 'Schema evolution',
  Retry: 'Retry',
  SchemaValidation: 'Schema validation',
  DQRuleChecks: 'Data quality rule checks',
  Archive: 'Archive',
  MicroBatch: 'Micro-batch',
  DataScienceAlgorithms: 'Data science algorithms',
  CustomCode: 'Custom code',
  Compression: 'Compression',
  ExternalWidget: 'External widget',
  Cache: 'Cache',
};

export const BEHAVIOR_TYPE_OPTIONS = BEHAVIOR_TYPE_VALUES.map((value) => ({
  value,
  label: BEHAVIOR_TYPE_LABELS[value],
}));

export function behaviorTypeLabel(value: string): string {
  return BEHAVIOR_TYPE_LABELS[value as BehaviorType] ?? value;
}

export const behaviorTypeToStageMap: Record<BehaviorType, StageType[]> = {
  Logging: ['Begin', 'End'],
  SourceRetrieval: ['Acquire'],
  TargetInsertUpdate: ['Transmit'],
  Transformation: ['Process'],
  Encryption: ['Process', 'Package'],
  Formatting: ['Process'],
  Instrumentation: ['Begin', 'End'],
  lineageTracking: ['Begin', 'End'],
  KeyGeneration: ['Process'],
  Masking: ['Process'],
  Deduplication: ['Process'],
  SchemaEvolution: ['Process'],
  Retry: ['Begin', 'Acquire', 'Process', 'Package', 'Transmit', 'End'],
  SchemaValidation: ['Process'],
  DQRuleChecks: ['Process'],
  Archive: ['Package'],
  MicroBatch: ['Process'],
  DataScienceAlgorithms: ['Process'],
  CustomCode: [
    'Begin',
    'Acquire',
    'Process',
    'Package',
    'Transmit',
    'End',
  ],
  Compression: ['Process', 'Package'],
  ExternalWidget: ['Process'],
  Cache: ['Process', 'Package'],
};
