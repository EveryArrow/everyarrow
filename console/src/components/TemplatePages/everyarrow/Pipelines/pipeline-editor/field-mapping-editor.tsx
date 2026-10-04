import { useState } from 'react';
import type { SourceToTargetMapping } from '../../../../../models/everyarrow/SourceToTargetMapping';
import { Card, CardContent, CardHeader, CardTitle } from '../../../../card';
import { Button } from '../../../../button';
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from '../../../../table';
import {
  Select,
  SelectContent,
  SelectItem,
  SelectTrigger,
  SelectValue,
} from '../../../../select';
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from '../../../../dialog';
import { Plus, Edit, Trash2 } from 'lucide-react';
import { usePipelineStore } from './store';
import { dataTypeLabel } from '../../../../../models/everyarrow/DataType';

export function FieldMappingEditor() {
  const { metadata, addFieldMapping, updateFieldMapping, deleteFieldMapping } =
    usePipelineStore();

  const [isAddDialogOpen, setIsAddDialogOpen] = useState(false);
  const [isEditDialogOpen, setIsEditDialogOpen] = useState(false);
  const [currentMappingIndex, setCurrentMappingIndex] = useState<number | null>(
    null
  );
  const [newMapping, setNewMapping] = useState<SourceToTargetMapping>({
    sourceField: { name: '', dataType: 'String', isNullable: true },
    targetField: { name: '', dataType: 'String', isNullable: true },
  });
  const sourceFields = metadata.sourceResourceToProcess.fields;
  const targetFields = metadata.targetResourceToProcess.fields;

  const handleAddMapping = () => {
    addFieldMapping(newMapping);
    resetNewMapping();
    setIsAddDialogOpen(false);
  };

  const handleEditMapping = () => {
    if (currentMappingIndex !== null) {
      updateFieldMapping(currentMappingIndex, newMapping);
      setIsEditDialogOpen(false);
    }
  };

  const handleDeleteMapping = (index: number) => {
    deleteFieldMapping(index);
  };

  const openEditDialog = (index: number) => {
    setCurrentMappingIndex(index);
    const mapping = metadata.S2TMap[index];
    setNewMapping({ ...mapping });
    setIsEditDialogOpen(true);
  };

  const handleSourceFieldChange = (fieldName: string) => {
    const field = sourceFields.find((f) => f.name === fieldName);
    if (field) {
      setNewMapping({
        ...newMapping,
        sourceField: field,
      });
    }
  };

  const handleTargetFieldChange = (fieldName: string) => {
    const field = targetFields.find((f) => f.name === fieldName);
    if (field) {
      setNewMapping({
        ...newMapping,
        targetField: field,
      });
    }
  };

  const resetNewMapping = () => {
    setNewMapping({
      sourceField: { name: '', dataType: 'String', isNullable: true },
      targetField: { name: '', dataType: 'String', isNullable: true },
    });
  };

  const handleOpenAddDialog = () => {
    resetNewMapping();
    setIsAddDialogOpen(true);
  };

  return (
    <Card className="mb-6">
      <CardHeader className="flex flex-row items-center justify-between bg-white border-b">
        <CardTitle className="text-secondary">Field Mappings</CardTitle>
        <Dialog open={isAddDialogOpen} onOpenChange={setIsAddDialogOpen}>
          <DialogTrigger asChild>
            <Button
              size="sm"
              className="h-8 bg-primary hover:bg-primary/90"
              onClick={handleOpenAddDialog}
            >
              <Plus className="mr-2 h-4 w-4" />
              Add Mapping
            </Button>
          </DialogTrigger>
          <DialogContent className="max-w-5xl bg-white border shadow-lg max-h-[90vh] overflow-y-auto">
            <DialogHeader>
              <DialogTitle>Add Field Mapping</DialogTitle>
            </DialogHeader>
            <div className="grid gap-4 py-4">
              <div className="grid grid-cols-2 gap-4">
                <div className="space-y-2">
                  <h3 className="font-medium">Source Field</h3>
                  <Select
                    value={newMapping.sourceField.name}
                    onValueChange={handleSourceFieldChange}
                  >
                    <SelectTrigger>
                      <SelectValue placeholder="Select source field" />
                    </SelectTrigger>
                    <SelectContent className="bg-white max-h-64 overflow-y-auto">
                      {sourceFields.map((field) => (
                        <SelectItem key={field.name} value={field.name}>
                          {field.name} ({dataTypeLabel(field.dataType)})
                        </SelectItem>
                      ))}
                    </SelectContent>
                  </Select>
                </div>
                <div className="space-y-2">
                  <h3 className="font-medium">Target Field</h3>
                  <Select
                    value={newMapping.targetField.name}
                    onValueChange={handleTargetFieldChange}
                  >
                    <SelectTrigger>
                      <SelectValue placeholder="Select target field" />
                    </SelectTrigger>
                    <SelectContent className="bg-white max-h-64 overflow-y-auto">
                      {targetFields.map((field) => (
                        <SelectItem key={field.name} value={field.name}>
                          {field.name} ({dataTypeLabel(field.dataType)})
                        </SelectItem>
                      ))}
                    </SelectContent>
                  </Select>
                </div>
              </div>

              <Button
                onClick={handleAddMapping}
                className="bg-primary hover:bg-primary/90"
                disabled={
                  !newMapping.sourceField.name || !newMapping.targetField.name
                }
              >
                Add Mapping
              </Button>
            </div>
          </DialogContent>
        </Dialog>

        <Dialog open={isEditDialogOpen} onOpenChange={setIsEditDialogOpen}>
          <DialogContent className="max-w-4xl bg-white border shadow-lg max-h-[90vh] overflow-y-auto">
            <DialogHeader>
              <DialogTitle>Edit Field Mapping</DialogTitle>
            </DialogHeader>
            <div className="grid gap-4 py-4">
              <div className="grid grid-cols-2 gap-4">
                <div className="space-y-2">
                  <h3 className="font-medium">Source Field</h3>
                  <Select
                    value={newMapping.sourceField.name}
                    onValueChange={handleSourceFieldChange}
                  >
                    <SelectTrigger>
                      <SelectValue placeholder="Select source field" />
                    </SelectTrigger>
                    <SelectContent className="bg-white max-h-64 overflow-y-auto">
                      {sourceFields.map((field) => (
                        <SelectItem key={field.name} value={field.name}>
                          {field.name} ({dataTypeLabel(field.dataType)})
                        </SelectItem>
                      ))}
                    </SelectContent>
                  </Select>
                </div>
                <div className="space-y-2">
                  <h3 className="font-medium">Target Field</h3>
                  <Select
                    value={newMapping.targetField.name}
                    onValueChange={handleTargetFieldChange}
                  >
                    <SelectTrigger>
                      <SelectValue placeholder="Select target field" />
                    </SelectTrigger>
                    <SelectContent className="bg-white max-h-64 overflow-y-auto">
                      {targetFields.map((field) => (
                        <SelectItem key={field.name} value={field.name}>
                          {field.name} ({dataTypeLabel(field.dataType)})
                        </SelectItem>
                      ))}
                    </SelectContent>
                  </Select>
                </div>
              </div>

              <Button
                onClick={handleEditMapping}
                className="bg-primary hover:bg-primary/90"
                disabled={
                  !newMapping.sourceField.name || !newMapping.targetField.name
                }
              >
                Save Changes
              </Button>
            </div>
          </DialogContent>
        </Dialog>
      </CardHeader>
      <CardContent className="bg-white pt-6">
        <div className="rounded-md border">
          <Table>
            <TableHeader className="bg-gray-100">
              <TableRow>
                <TableHead>Source</TableHead>
                <TableHead>Target Field</TableHead>
                <TableHead className="w-[100px]">Actions</TableHead>
              </TableRow>
            </TableHeader>
            <TableBody>
              {metadata.S2TMap.map((mapping, index) => (
                <TableRow key={index}>
                  <TableCell>
                    <div className="flex items-center">
                      <div>
                        <div>{mapping.sourceField.name}</div>
                        <div className="text-xs text-muted-foreground">
                          {dataTypeLabel(mapping.sourceField.dataType)}
                        </div>
                      </div>
                    </div>
                  </TableCell>
                  <TableCell>
                    <div className="flex items-center">
                      <div>
                        <div>{mapping.targetField.name}</div>
                        <div className="text-xs text-muted-foreground">
                          {dataTypeLabel(mapping.targetField.dataType)}
                        </div>
                      </div>
                    </div>
                  </TableCell>
                  <TableCell>
                    <div className="flex space-x-2">
                      <Button
                        variant="ghost"
                        size="icon"
                        onClick={() => openEditDialog(index)}
                      >
                        <Edit className="h-4 w-4 text-secondary" />
                        <span className="sr-only">Edit</span>
                      </Button>
                      <Button
                        variant="ghost"
                        size="icon"
                        onClick={() => handleDeleteMapping(index)}
                      >
                        <Trash2 className="h-4 w-4 text-secondary" />
                        <span className="sr-only">Delete</span>
                      </Button>
                    </div>
                  </TableCell>
                </TableRow>
              ))}
              {metadata.S2TMap.length === 0 && (
                <TableRow>
                  <TableCell
                    colSpan={5}
                    className="text-center text-muted-foreground py-6"
                  >
                    No field mappings found. Add your first mapping.
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
        </div>
      </CardContent>
    </Card>
  );
}
