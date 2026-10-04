import { principalDraftStorage } from '../../../../../services/impersonationTransport';
import { create } from 'zustand';
import { createJSONStorage, devtools, persist } from 'zustand/middleware';
import { toast } from 'sonner';
import { PipelineMetadata } from '../../../../../models/everyarrow/PipelineMetadata';
import { Resource } from '../../../../../models/everyarrow/Resource';
import { Behavior } from '../../../../../models/everyarrow/Bahavior';
import { SourceToTargetMapping } from '../../../../../models/everyarrow/SourceToTargetMapping';

// Define all available behaviors with their default properties
export const availableBehaviors: Behavior[] = [
  {
    name: 'Instrumentation',
    description: 'For instrumentation of the pipeline',
    behaviorType: 'Instrumentation',
    properties: {},
  },
  {
    name: 'Source Retrieval',
    description: 'For retrieving data from the source resource',
    behaviorType: 'SourceRetrieval',
    properties: {},
    stage: 'Acquire',
    order: 1,
  },
  {
    name: 'Target Insert Update',
    description: 'For writing data to the target resource',
    behaviorType: 'TargetInsertUpdate',
    properties: {},
    stage: 'Transmit',
    order: 1,
  },
  {
    name: 'Transformation',
    description: 'Apply transformation using DEAL',
    behaviorType: 'Transformation',
    properties: {},
    stage: 'Process',
    order: 1,
  },
];

// Define validation errors interface
interface ValidationErrors {
  pipelineHeader?: {
    shortName?: string;
    templateType?: string;
  };
  fieldMappings?: {
    general?: string;
    mappings?: Record<
      number,
      {
        sourceField?: string;
        targetField?: string;
        transformationRule?: string;
      }
    >;
  };
  behaviors?: {
    general?: string;
    behaviors?: Record<
      number,
      {
        name?: string;
        behaviorType?: string;
        stage?: string;
      }
    >;
  };
  resources?: {
    source?: {
      resourceName?: string;
      server?: string;
      fields?: string;
    };
    target?: {
      resourceName?: string;
      server?: string;
      fields?: string;
    };
  };
  globalProperties?: {
    general?: string;
  };
}

interface PipelineStore {
  // State
  metadata: PipelineMetadata;
  isLoading: boolean;
  isDirty: boolean;
  validationErrors: ValidationErrors;
  isNew: boolean;

  setIsNew: (isNew: boolean) => void;
  // Actions
  setMetadata: (metadata: PipelineMetadata) => void;
  updateMetadata: (updatedMetadata: Partial<PipelineMetadata>) => void;
  updatePipelineHeader: (
    shortName: string,
    templateType: PipelineMetadata['templateType']
  ) => void;
  updateFieldMappings: (mappings: SourceToTargetMapping[]) => void;
  addFieldMapping: (mapping: SourceToTargetMapping) => void;
  updateFieldMapping: (index: number, mapping: SourceToTargetMapping) => void;
  deleteFieldMapping: (index: number) => void;
  updateBehaviors: (behaviors: Behavior[]) => void;
  addBehavior: (behavior: Behavior) => void;
  updateBehavior: (index: number, behavior: Behavior) => void;
  deleteBehavior: (index: number) => void;
  updateSourceResource: (resource: Resource) => void;
  updateTargetResource: (resource: Resource) => void;
  updateGlobalProperties: (properties: Record<string, string>) => void;
  addGlobalProperty: (key: string, value: string) => void;
  deleteGlobalProperty: (key: string) => void;

  // Validation
  validateMetadata: () => boolean;
  validatePipelineHeader: () => boolean;
  validateFieldMappings: () => boolean;
  validateBehaviors: () => boolean;
  validateResources: () => boolean;
  validateGlobalProperties: () => boolean;

  // Save/Load
  saveMetadata: () => void;
  exportMetadata: () => void;
  importMetadata: (importedMetadata: PipelineMetadata) => void;
  resetValidationErrors: () => void;

  // Behavior Specific Actions
  toggleBehaviorActive: (index: number) => void;
  updateBehaviorOrder: (index: number, newOrder: number) => void;
}

// Initial empty metadata
export const initialMetadata: PipelineMetadata = {
  id: '',
  shortName: '',
  description: '',
  templateType: 'FileToFile',
  S2TMap: [],
  behaviors: [],
  globalProperties: {},
  sourceResourceToProcess: {
    resourceID: 0,
    serverType: { id: 0, name: '' },
    resourceName: '',
    strategy: '',
    resourceProperties: {},
    server: {
      id: 0,
      name: '',
      type: 'File',
      additionalProperties: {},
      connectionDetails: {},
    },
    fields: [],
  },
  targetResourceToProcess: {
    resourceID: 0,
    serverType: { id: 0, name: '' },
    resourceName: '',
    strategy: '',
    resourceProperties: {},
    server: {
      id: 0,
      name: '',
      type: 'File',
      additionalProperties: {},
      connectionDetails: {},
    },
    fields: [],
  },
  createDate: new Date(),
  createdBy: '',
  lastUpdatedBy: '',
  lastUpdatedDate: null,
};

export const usePipelineStore = create<PipelineStore>()(
  devtools(
    persist(
      (set, get) => ({
        metadata: initialMetadata,
        isLoading: true,
        isDirty: false,
        validationErrors: {},
        isNew: false,

        setIsNew: (isNew) => set({ isNew }),

        setMetadata: (metadata) =>
          set({ metadata, isLoading: false, isDirty: false }),

        updateMetadata: (updatedMetadata) => {
          set((state) => ({
            metadata: { ...state.metadata, ...updatedMetadata },
            isDirty: true,
          }));
        },

        updatePipelineHeader: (shortName, templateType) => {
          set((state) => ({
            metadata: { ...state.metadata, shortName, templateType },
            isDirty: true,
          }));
          get().validatePipelineHeader();
        },

        updateFieldMappings: (mappings) => {
          set((state) => ({
            metadata: { ...state.metadata, S2TMap: mappings },
            isDirty: true,
          }));
          get().validateFieldMappings();
        },

        addFieldMapping: (mapping) => {
          // Find the highest order for the given stage
          const highestOrder = get()
            .metadata.behaviors.filter((b) => b.stage === mapping.stage)
            .reduce((max, b) => Math.max(max, b.order ?? -1), -1);

          // Set the new behavior's order to be one higher
          const newMapping = {
            ...mapping,
            order: highestOrder + 1,
          };
          set((state) => ({
            metadata: {
              ...state.metadata,
              S2TMap: [...state.metadata.S2TMap, newMapping],
            },
            isDirty: true,
          }));
          get().validateFieldMappings();
        },

        updateFieldMapping: (index, mapping) => {
          set((state) => {
            const updatedMappings = [...state.metadata.S2TMap];
            updatedMappings[index] = mapping;
            return {
              metadata: { ...state.metadata, S2TMap: updatedMappings },
              isDirty: true,
            };
          });
          get().validateFieldMappings();
        },

        deleteFieldMapping: (index) => {
          set((state) => {
            const updatedMappings = state.metadata.S2TMap.filter(
              (_, i) => i !== index
            );
            return {
              metadata: { ...state.metadata, S2TMap: updatedMappings },
              isDirty: true,
            };
          });
          get().validateFieldMappings();
        },

        updateBehaviors: (behaviors) => {
          set((state) => ({
            metadata: { ...state.metadata, behaviors },
            isDirty: true,
          }));
          get().validateBehaviors();
        },

        addBehavior: (behavior) => {
          // Find the highest order for the given stage
          const highestOrder = get()
            .metadata.behaviors.filter((b) => b.stage === behavior.stage)
            .reduce((max, b) => Math.max(max, b.order ?? -1), -1);

          // Set the new behavior's order to be one higher
          const newBehavior = {
            ...behavior,
            order: highestOrder + 1,
          };

          set((state) => ({
            metadata: {
              ...state.metadata,
              behaviors: [...state.metadata.behaviors, newBehavior],
            },
            isDirty: true,
          }));
          get().validateBehaviors();
        },

        updateBehavior: (index, behavior) => {
          set((state) => {
            const updatedBehaviors = [...state.metadata.behaviors];
            updatedBehaviors[index] = behavior;
            return {
              metadata: { ...state.metadata, behaviors: updatedBehaviors },
              isDirty: true,
            };
          });
          get().validateBehaviors();
        },

        deleteBehavior: (index) => {
          set((state) => {
            const updatedBehaviors = state.metadata.behaviors.filter(
              (_, i) => i !== index
            );
            return {
              metadata: { ...state.metadata, behaviors: updatedBehaviors },
              isDirty: true,
            };
          });
          get().validateBehaviors();
        },

        updateSourceResource: (resource) => {
          set((state) => ({
            metadata: { ...state.metadata, sourceResourceToProcess: resource },
            isDirty: true,
          }));
          get().validateResources();
        },

        updateTargetResource: (resource) => {
          set((state) => ({
            metadata: { ...state.metadata, targetResourceToProcess: resource },
            isDirty: true,
          }));
          get().validateResources();
        },

        updateGlobalProperties: (properties) => {
          set((state) => ({
            metadata: { ...state.metadata, globalProperties: properties },
            isDirty: true,
          }));
          get().validateGlobalProperties();
        },

        addGlobalProperty: (key, value) => {
          set((state) => ({
            metadata: {
              ...state.metadata,
              globalProperties: {
                ...state.metadata.globalProperties,
                [key]: value,
              },
            },
            isDirty: true,
          }));
          get().validateGlobalProperties();
        },

        deleteGlobalProperty: (key) => {
          set((state) => {
            const updatedProperties = { ...state.metadata.globalProperties };
            delete updatedProperties[key];
            return {
              metadata: {
                ...state.metadata,
                globalProperties: updatedProperties,
              },
              isDirty: true,
            };
          });
          get().validateGlobalProperties();
        },

        validateMetadata: () => {
          const isHeaderValid = get().validatePipelineHeader();
          const areMappingsValid = get().validateFieldMappings();
          const areBehaviorsValid = get().validateBehaviors();
          const areResourcesValid = get().validateResources();
          const arePropertiesValid = get().validateGlobalProperties();

          return (
            isHeaderValid &&
            areMappingsValid &&
            areBehaviorsValid &&
            areResourcesValid &&
            arePropertiesValid
          );
        },

        validatePipelineHeader: () => {
          const { shortName, templateType } = get().metadata;
          const errors: ValidationErrors = { ...get().validationErrors };

          if (!errors.pipelineHeader) {
            errors.pipelineHeader = {};
          }

          // Clear previous errors
          errors.pipelineHeader.shortName = 'l';
          errors.pipelineHeader.templateType = '';

          let isValid = true;

          if (!shortName.trim()) {
            errors.pipelineHeader.shortName = 'Pipeline name is required';
            isValid = false;
          }

          if (!templateType) {
            errors.pipelineHeader.templateType = 'Template type is required';
            isValid = false;
          }

          set({ validationErrors: errors });
          return isValid;
        },

        validateFieldMappings: () => {
          const { S2TMap } = get().metadata;
          const errors: ValidationErrors = { ...get().validationErrors };

          if (!errors.fieldMappings) {
            errors.fieldMappings = { mappings: {} };
          }

          // Clear previous errors
          errors.fieldMappings.general = '';
          errors.fieldMappings.mappings = {};

          let isValid = true;

          S2TMap.forEach((mapping, index) => {
            errors.fieldMappings!.mappings![index] = {};

            if (mapping.transformationRule) {
              // Validate transformation rule
              if (!mapping.transformationRule.name) {
                errors.fieldMappings!.mappings![index].transformationRule =
                  'Transformation name is required';
                isValid = false;
              }

              if (!mapping.transformationRule.expression) {
                errors.fieldMappings!.mappings![index].transformationRule =
                  'Transformation expression is required';
                isValid = false;
              }
            } else {
              // Validate direct mapping
              if (!mapping.sourceField.name) {
                errors.fieldMappings!.mappings![index].sourceField =
                  'Source field is required';
                isValid = false;
              }
            }

            if (!mapping.targetField.name) {
              errors.fieldMappings!.mappings![index].targetField =
                'Target field is required';
              isValid = false;
            }
          });

          set({ validationErrors: errors });
          return isValid;
        },

        validateBehaviors: () => {
          const { behaviors } = get().metadata;
          const errors: ValidationErrors = { ...get().validationErrors };

          if (!errors.behaviors) {
            errors.behaviors = { behaviors: {} };
          }

          // Clear previous errors
          errors.behaviors.general = '';
          errors.behaviors.behaviors = {};

          let isValid = true;

          behaviors.forEach((behavior, index) => {
            errors.behaviors!.behaviors![index] = {};

            if (!behavior.name) {
              errors.behaviors!.behaviors![index].name =
                'Behavior name is required';
              isValid = false;
            }

            if (!behavior.behaviorType) {
              errors.behaviors!.behaviors![index].behaviorType =
                'Behavior type is required';
              isValid = false;
            }

            if (!behavior.stage) {
              errors.behaviors!.behaviors![index].stage = 'Stage is required';
              isValid = false;
            } else {
              // Check if the behavior type is allowed for the selected stage
              const allowedStages =
                behaviorTypeToStageMap[behavior.behaviorType] || [];
              if (!allowedStages.includes(behavior.stage)) {
                errors.behaviors!.behaviors![index].stage =
                  `${behavior.behaviorType} cannot be used in ${behavior.stage} stage`;
                isValid = false;
              }
            }
          });

          set({ validationErrors: errors });
          return isValid;
        },

        validateResources: () => {
          const { sourceResourceToProcess, targetResourceToProcess } =
            get().metadata;
          const errors: ValidationErrors = { ...get().validationErrors };

          if (!errors.resources) {
            errors.resources = { source: {}, target: {} };
          }

          // Clear previous errors
          errors.resources.source = {};
          errors.resources.target = {};

          let isValid = true;

          // Validate source resource
          if (!sourceResourceToProcess.resourceName) {
            errors.resources.source!.resourceName = 'Resource name is required';
            isValid = false;
          }

          if (!sourceResourceToProcess.server.name) {
            errors.resources.source!.server = 'Server name is required';
            isValid = false;
          }

          if (sourceResourceToProcess.fields.length === 0) {
            errors.resources.source!.fields = 'At least one field is required';
            isValid = false;
          }

          // Validate target resource
          if (!targetResourceToProcess.resourceName) {
            errors.resources.target!.resourceName = 'Resource name is required';
            isValid = false;
          }

          if (!targetResourceToProcess.server.name) {
            errors.resources.target!.server = 'Server name is required';
            isValid = false;
          }

          if (targetResourceToProcess.fields.length === 0) {
            errors.resources.target!.fields = 'At least one field is required';
            isValid = false;
          }

          set({ validationErrors: errors });
          return isValid;
        },

        validateGlobalProperties: () => {
          // No specific validation for global properties currently
          return true;
        },

        saveMetadata: () => {
          const isValid = get().validateMetadata();

          if (!isValid) {
            toast.error('Please fix the validation errors before saving.');
            return;
          }

          // In a real application, this would save to a backend
          console.log('Saving pipeline metadata:', get().metadata);

          toast.error(
            `Pipeline "${get().metadata.shortName}" has been saved successfully.`
          );

          set({ isDirty: false });
        },

        exportMetadata: () => {
          const isValid = get().validateMetadata();

          if (!isValid) {
            toast.error('Please fix the validation errors before exporting.');
            return;
          }

          const dataStr = JSON.stringify(get().metadata, null, 2);
          const dataUri =
            'data:application/json;charset=utf-8,' +
            encodeURIComponent(dataStr);

          const exportFileDefaultName = `${get().metadata.shortName.toLowerCase().replace(/\s+/g, '-')}-pipeline.json`;

          const linkElement = document.createElement('a');
          linkElement.setAttribute('href', dataUri);
          linkElement.setAttribute('download', exportFileDefaultName);
          linkElement.click();
        },

        importMetadata: (importedMetadata) => {
          set({
            metadata: importedMetadata,
            isDirty: true,
          });

          toast.error(
            `Pipeline "${importedMetadata.shortName}" has been imported successfully.`
          );
        },

        resetValidationErrors: () => {
          set({ validationErrors: {} });
        },

        toggleBehaviorActive: (index) => {
          set((state) => {
            const updatedBehaviors = [...state.metadata.behaviors];
            updatedBehaviors[index] = {
              ...updatedBehaviors[index],
              isActive: !updatedBehaviors[index].isActive,
            };
            return {
              metadata: { ...state.metadata, behaviors: updatedBehaviors },
              isDirty: true,
            };
          });
          get().validateBehaviors();
        },

        updateBehaviorOrder: (index, newOrder) => {
          set((state) => {
            const updatedBehaviors = [...state.metadata.behaviors];
            const behavior = updatedBehaviors[index];
            const oldOrder = behavior.order ?? index;
            const stage = behavior.stage;

            // Update orders of other behaviors in the same stage
            updatedBehaviors.forEach((b, i) => {
              if (b.stage === stage && i !== index && b.order !== undefined) {
                if (
                  newOrder > oldOrder &&
                  b.order > oldOrder &&
                  b.order <= newOrder
                ) {
                  b.order--;
                } else if (
                  newOrder < oldOrder &&
                  b.order >= newOrder &&
                  b.order < oldOrder
                ) {
                  b.order++;
                }
              }
            });

            // Update the order of the target behavior
            behavior.order = newOrder;

            return {
              metadata: { ...state.metadata, behaviors: updatedBehaviors },
              isDirty: true,
            };
          });
        },
      }),
      {
        name: 'pipeline-metadata-storage',
        partialize: (state) => ({ metadata: state.metadata }),
        storage: createJSONStorage(() => principalDraftStorage(localStorage)),
      }
    )
  )
);
const behaviorTypeToStageMap: Record<string, string[]> = {
  Enrich: ['PreSource', 'PostSource', 'PreTarget', 'PostTarget'],
  Filter: ['PreSource', 'PostSource', 'PreTarget', 'PostTarget'],
  Transform: ['PreSource', 'PostSource', 'PreTarget', 'PostTarget'],
  Route: ['PreSource', 'PostSource', 'PreTarget', 'PostTarget'],
};
