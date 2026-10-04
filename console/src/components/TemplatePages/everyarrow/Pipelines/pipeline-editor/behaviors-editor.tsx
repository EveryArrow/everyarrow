import { useState } from 'react';
import { Button } from '../../../../button';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '../../../../table';
import { Input } from '../../../../input';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogFooter,
} from '../../../../dialog';
import { Trash2, Settings } from 'lucide-react';
import { usePipelineStore } from './store';
import type { Behavior } from '../../../../../models/everyarrow/Bahavior';
import type { StageType } from '../../../../../models/everyarrow/StageType';
import { Card, CardHeader, CardTitle, CardContent } from '../../../../card';
import { Label } from '../../../../label';
import { ResourceEditor } from './resource-editor';

// Define the allowed behavior types
const STAGED_BEHAVIOR_TYPES = [
  'SourceRetrieval',
  'TargetInsertUpdate',
  'Transformation',
];
const NON_STAGED_BEHAVIOR_TYPES = ['Instrumentation'];

// Define the stage mapping for specific behaviors
const BEHAVIOR_STAGE_MAP: Record<string, StageType> = {
  SourceRetrieval: 'Acquire',
  TargetInsertUpdate: 'Transmit',
  Transformation: 'Process',
};

export function BehaviorsEditor() {
  const { metadata, updateBehavior } = usePipelineStore();

  const [isEditDialogOpen, setIsEditDialogOpen] = useState(false);
  const [currentBehaviorIndex, setCurrentBehaviorIndex] = useState<
    number | null
  >(null);
  const [editedBehavior, setEditedBehavior] = useState<Behavior | null>(null);
  const [newPropertyKey, setNewPropertyKey] = useState('');
  const [newPropertyValue, setNewPropertyValue] = useState('');

  const handleEditBehavior = () => {
    if (currentBehaviorIndex !== null && editedBehavior) {
      updateBehavior(currentBehaviorIndex, editedBehavior);
      setIsEditDialogOpen(false);
    }
  };

  const openEditDialog = (index: number) => {
    setCurrentBehaviorIndex(index);
    setEditedBehavior({ ...metadata.behaviors[index] });
    setIsEditDialogOpen(true);
  };

  const addProperty = () => {
    if (!editedBehavior || newPropertyKey.trim() === '') return;

    setEditedBehavior({
      ...editedBehavior,
      properties: {
        ...editedBehavior.properties,
        [newPropertyKey]: newPropertyValue,
      },
    });

    setNewPropertyKey('');
    setNewPropertyValue('');
  };

  const removeProperty = (key: string) => {
    if (!editedBehavior) return;

    const updatedProperties = { ...editedBehavior.properties };
    delete updatedProperties[key];

    setEditedBehavior({
      ...editedBehavior,
      properties: updatedProperties,
    });
  };

  // Filter behaviors to only show the specified ones
  const getFilteredBehaviors = () => {
    // Filter to only the specified behavior types
    return metadata.behaviors.filter(
      (behavior) =>
        STAGED_BEHAVIOR_TYPES.includes(behavior.behaviorType) ||
        NON_STAGED_BEHAVIOR_TYPES.includes(behavior.behaviorType)
    );
  };

  // Get staged behaviors (Source Retrieval and Target Insert Update)
  const getStagedBehaviors = () => {
    return getFilteredBehaviors().filter((behavior) =>
      STAGED_BEHAVIOR_TYPES.includes(behavior.behaviorType)
    );
  };

  // Get non-staged behaviors (Instrumentation)
  const getNonStagedBehaviors = () => {
    return getFilteredBehaviors().filter((behavior) =>
      NON_STAGED_BEHAVIOR_TYPES.includes(behavior.behaviorType)
    );
  };

  // Show all stages but only populate with specific behaviors
  const getAllStagesWithFilteredBehaviors = () => {
    // Create object with all stages
    const behaviorsByStage: Record<StageType, Behavior[]> = {
      Begin: [],
      Acquire: [],
      Process: [],
      Package: [],
      Transmit: [],
      End: [],
    };

    // Only place Source Retrieval in Acquire and Target Insert Update in Transmit
    getStagedBehaviors().forEach((behavior) => {
      const stage = BEHAVIOR_STAGE_MAP[behavior.behaviorType];
      if (stage && behaviorsByStage[stage]) {
        behaviorsByStage[stage].push(behavior);
      }
    });

    return behaviorsByStage;
  };

  // Get behavior index from the full behaviors array
  const getBehaviorIndex = (behavior: Behavior) => {
    return metadata.behaviors.findIndex(
      (b) => b.behaviorType === behavior.behaviorType
    );
  };

  return (
    <Card className="mb-6">
      <CardHeader className="flex flex-row items-center justify-between bg-white border-b">
        <CardTitle className="text-secondary">Behaviors</CardTitle>
      </CardHeader>
      <CardContent className="bg-white">
        {/* Staged Behaviors Section - Pipeline Stages */}
        <div>
          <h3 className="text-sm font-medium mb-3 mt-6">Staged Behaviors</h3>
          <div className="grid grid-cols-1 md:grid-cols-2 lg:grid-cols-3 xl:grid-cols-6 gap-4">
            {Object.entries(getAllStagesWithFilteredBehaviors()).map(
              ([stage, behaviors]) => (
                <div
                  key={stage}
                  className="bg-gray-50 rounded-md overflow-hidden"
                >
                  <div className="bg-gray-200 p-3 font-medium">{stage}</div>
                  <div className="p-2 space-y-2">
                    {behaviors && behaviors.length > 0 ? (
                      behaviors.map((behavior) => (
                        <div
                          key={`${behavior.behaviorType}`}
                          className="relative flex flex-col bg-white rounded-md border shadow-sm border-gray-200"
                        >
                          <div className="p-3 pl-4">
                            <div className="font-medium">{behavior.name}</div>
                            <div className="text-sm text-gray-500 mt-1">
                              {behavior.description}
                            </div>
                            <div className="flex items-center justify-between mt-2">
                              <div className="text-xs px-2 py-1 bg-gray-100 rounded-md">
                                {behavior.behaviorType}
                              </div>
                              <div className="flex space-x-1">
                                <Button
                                  variant="ghost"
                                  size="icon"
                                  onClick={() =>
                                    openEditDialog(getBehaviorIndex(behavior))
                                  }
                                  title="Settings"
                                >
                                  <Settings className="h-5 w-5 text-gray-600" />
                                </Button>
                              </div>
                            </div>
                          </div>
                        </div>
                      ))
                    ) : (
                      <div className="text-center text-sm text-gray-500 py-4">
                        No behaviors
                      </div>
                    )}
                  </div>
                </div>
              )
            )}
          </div>
        </div>

        {/* Non-Staged Behaviors Section - Shown First */}
        <div>
          <h3 className="text-sm font-medium mb-3 mt-6">
            Non-Staged Behaviors
          </h3>
          <div className="grid grid-cols-1 gap-4">
            {getNonStagedBehaviors().length > 0 ? (
              getNonStagedBehaviors().map((behavior) => (
                <div
                  key={`${behavior.behaviorType}`}
                  className="relative flex flex-col bg-white rounded-md border shadow-sm border-gray-200"
                >
                  <div className="p-4">
                    <div className="font-medium">{behavior.name}</div>
                    <div className="text-sm text-gray-500 mt-1">
                      {behavior.description || 'No description'}
                    </div>
                    <div className="flex items-center justify-between mt-3">
                      <div className="text-xs px-2 py-1 bg-gray-100 rounded-md">
                        {behavior.behaviorType}
                      </div>
                      <div className="flex space-x-1">
                        <Button
                          variant="ghost"
                          size="icon"
                          onClick={() =>
                            openEditDialog(getBehaviorIndex(behavior))
                          }
                          title="Settings"
                        >
                          <Settings className="h-5 w-5 text-gray-600" />
                        </Button>
                      </div>
                    </div>
                  </div>
                </div>
              ))
            ) : (
              <div className="text-center text-sm text-gray-500 py-4 border rounded-md">
                No non-staged behaviors found
              </div>
            )}
          </div>
        </div>

        <Dialog open={isEditDialogOpen} onOpenChange={setIsEditDialogOpen}>
          <DialogContent className="max-w-6xl bg-white border shadow-lg ">
            <DialogHeader>
              <DialogTitle>Edit Behavior</DialogTitle>
            </DialogHeader>
            <div className="grid gap-4 py-4 overflow-y-auto flex-grow max-h-[70vh] px-2 custom-scrollbar">
              {editedBehavior && (
                <div className="grid gap-4 py-4">
                  {/* Show ResourceEditor for SourceRetrieval and TargetInsertUpdate behaviors */}
                  {editedBehavior.behaviorType === 'SourceRetrieval' && (
                    <div className="mb-6 max-w-full overflow-hidden">
                      <ResourceEditor
                        resourceType="source"
                        behaviorType={editedBehavior.behaviorType}
                      />
                    </div>
                  )}
                  {editedBehavior.behaviorType === 'TargetInsertUpdate' && (
                    <div className="mb-6 max-w-full overflow-hidden">
                      <ResourceEditor
                        resourceType="target"
                        behaviorType={editedBehavior.behaviorType}
                      />
                    </div>
                  )}
                  {editedBehavior.behaviorType === 'Transformation' && (
                    <div className="mb-6 max-w-full overflow-hidden">
                      <ResourceEditor
                        resourceType="source"
                        columns={['Fields']}
                        behaviorType={editedBehavior.behaviorType}
                      />
                    </div>
                  )}

                  <div className="space-y-4">
                    <div className="flex justify-between items-center">
                      <Label className="text-sm font-medium">Properties</Label>
                    </div>

                    <div className="space-y-2">
                      <div className="flex gap-2">
                        <Input
                          placeholder="Property key"
                          value={newPropertyKey}
                          onChange={(e) => setNewPropertyKey(e.target.value)}
                        />
                        <Input
                          placeholder="Property value"
                          value={newPropertyValue}
                          onChange={(e) => setNewPropertyValue(e.target.value)}
                        />
                        <Button
                          type="button"
                          onClick={addProperty}
                          className="shrink-0 bg-primary hover:bg-primary/90"
                          disabled={!newPropertyKey.trim()}
                        >
                          Add
                        </Button>
                      </div>
                    </div>

                    {Object.keys(editedBehavior.properties).length > 0 ? (
                      <div className="rounded-md border">
                        <Table>
                          <TableHeader className="bg-gray-100">
                            <TableRow>
                              <TableHead>Key</TableHead>
                              <TableHead>Value</TableHead>
                              <TableHead className="w-[80px]">
                                Actions
                              </TableHead>
                            </TableRow>
                          </TableHeader>
                          <TableBody>
                            {Object.entries(editedBehavior.properties).map(
                              ([key, value]) => (
                                <TableRow key={key}>
                                  <TableCell>{key}</TableCell>
                                  <TableCell>{String(value)}</TableCell>
                                  <TableCell>
                                    <Button
                                      variant="ghost"
                                      size="icon"
                                      onClick={() => removeProperty(key)}
                                    >
                                      <Trash2 className="h-4 w-4 text-secondary" />
                                      <span className="sr-only">Delete</span>
                                    </Button>
                                  </TableCell>
                                </TableRow>
                              )
                            )}
                          </TableBody>
                        </Table>
                      </div>
                    ) : (
                      <div className="text-center text-sm text-muted-foreground py-4 border rounded-md">
                        No properties added yet
                      </div>
                    )}
                  </div>
                </div>
              )}
            </div>
            <DialogFooter>
              <Button
                onClick={handleEditBehavior}
                className="bg-primary hover:bg-primary/90"
              >
                Save Changes
              </Button>
            </DialogFooter>
          </DialogContent>
        </Dialog>
      </CardContent>
    </Card>
  );
}
