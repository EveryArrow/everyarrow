import { useEffect, useRef, useCallback } from 'react';
import { useWarnBeforeLeaving } from '../../../../../projects/useWarnBeforeLeaving';
import { PipelineHeader } from './pipeline-header';
import { FieldMappingEditor } from './field-mapping-editor';
import { BehaviorsEditor } from './behaviors-editor';
import { GlobalPropertiesEditor } from './global-properties-editor';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '../../../../tabs';
import { usePipelineStore } from './store';
import { useSearchParams } from 'react-router-dom';
import { emitCustomEvent } from 'react-custom-events';
import { JSONView } from './json-view';
import { ResourceDataPreview } from './ResourceDataPreview';

const DEFAULT_VIEW = 'pipeline-editor';

export function PipelineEditor() {
  const [searchParams, setSearchParams] = useSearchParams();
  const rawView = searchParams.get('view');
  const view = rawView ?? DEFAULT_VIEW;
  const tab =
    view === 'pipeline-overview'
      ? searchParams.get('tab') || DEFAULT_VIEW
      : view;

  const { metadata, isDirty } = usePipelineStore();
  useWarnBeforeLeaving(isDirty);

  // Create a ref to store the timer for debouncing
  const saveTimerRef = useRef<ReturnType<typeof setTimeout> | null>(null);

  // Debounced save function using useCallback to maintain reference stability
  const debouncedSave = useCallback(() => {
    // Clear any existing timer first
    if (saveTimerRef.current) {
      clearTimeout(saveTimerRef.current);
    }

    // Set a new timer for the latest changes
    saveTimerRef.current = setTimeout(() => {
      if (metadata && metadata.id && isDirty) {
        console.log('Auto-saving pipeline metadata...');
        emitCustomEvent('onPipelineSaveButtonClick');
      }
      // Clear the reference after executing
      saveTimerRef.current = null;
    }, 1000); // 1 second debounce delay
  }, [metadata, isDirty]);

  // Auto-save effect: Triggers the debounced save when metadata changes and is dirty
  useEffect(() => {
    if (metadata && metadata.id && isDirty) {
      debouncedSave();
    }

    // Clean up the timer on unmount
    return () => {
      if (saveTimerRef.current) {
        clearTimeout(saveTimerRef.current);
      }
    };
  }, [metadata, isDirty, debouncedSave]);

  const setTabSearchParam = (tab: string) => {
    setSearchParams((searchParams) => ({
      ...Object.fromEntries(searchParams),
      view: 'pipeline-overview',
      tab: tab,
    }));
  };

  useEffect(() => {
    if (rawView) {
      return;
    }

    setTabSearchParam(DEFAULT_VIEW);
  }, [rawView, setSearchParams]);

  if (!rawView) {
    return <div></div>;
  }

  if (!metadata || !metadata.id) {
    return (
      <div className="flex items-center justify-center min-h-screen">
        <div>
          No pipeline selected. Please select a pipeline from the list or create
          a new one.
        </div>
      </div>
    );
  }

  return (
    <div className="mx-auto p-6">
      <Tabs value={tab || view} onValueChange={setTabSearchParam}>
        {view === 'pipeline-overview' && (
          <TabsList className="w-full">
            <TabsTrigger
              value="pipeline-editor"
              className={`w-1/2 data-[state=active]:bg-primary data-[state=active]:text-white`}
            >
              Editor
            </TabsTrigger>
            <TabsTrigger
              value="pipeline-json"
              className={`w-1/2 data-[state=active]:bg-primary data-[state=active]:text-white`}
            >
              JSON
            </TabsTrigger>
          </TabsList>
        )}

        <TabsContent value="pipeline-editor">
          <PipelineHeader />
          <BehaviorsEditor />
          <GlobalPropertiesEditor />
        </TabsContent>

        <TabsContent value="pipeline-mapping">
          <FieldMappingEditor />
        </TabsContent>

        <TabsContent value="pipeline-json">
          <JSONView />
        </TabsContent>

        <TabsContent
          value="pipeline-preview"
          className="max-w-full overflow-hidden"
        >
          <ResourceDataPreview />
        </TabsContent>
      </Tabs>
    </div>
  );
}
