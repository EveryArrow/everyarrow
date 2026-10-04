import { useState } from 'react';
import useServersStrategies from '../../../../../hooks/useServerStrategies';
import type { Resource } from '../../../../../models/everyarrow/Resource';
import type { Field } from '../../../../../models/everyarrow/Field';
import type { SourceField } from '../../../../../models/everyarrow/SourceField';
import {
  DATA_TYPE_OPTIONS,
  dataTypeLabel,
  type DataType,
} from '../../../../../models/everyarrow/DataType';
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
import { Input } from '../../../../input';
// Added useServersStrategies import above
import {
  Dialog,
  DialogContent,
  DialogHeader,
  DialogTitle,
  DialogFooter,
} from '../../../../dialog';
import { Tabs, TabsContent, TabsList, TabsTrigger } from '../../../../tabs';
import { Plus, Edit, Trash2 } from 'lucide-react';
import { usePipelineStore } from './store';
import { ExpressionEditor } from './expression-editor';
import useCustomerServers from '../../../../../hooks/useCustomerServers';
import { Label } from '../../../../label';
import { Checkbox } from '../../../../checkbox';

interface ResourceEditorProps {
  resourceType: 'source' | 'target';
  columns?: string[];
  behaviorType?: string;
}

export function ResourceEditor({
  resourceType,
  columns,
  behaviorType,
}: ResourceEditorProps) {
 

  const { metadata, updateSourceResource, updateTargetResource } =
    usePipelineStore();

  const resource =
    resourceType === 'source'
      ? metadata.sourceResourceToProcess
      : metadata.targetResourceToProcess;

  const [isEditingResource, setIsEditingResource] = useState(false);
  const [editedResource, setEditedResource] = useState<Resource>(resource);
  const [isAddingField, setIsAddingField] = useState(false);
  const [isEditingField, setIsEditingField] = useState(false);
  const [currentFieldIndex, setCurrentFieldIndex] = useState<number | null>(
    null
  );
  const [newField, setNewField] = useState<Field | SourceField>({
    name: '',
    dataType: 'String',
    isNullable: false,
    ...(resourceType === 'source' ? { expression: '' } : {}),
  });
  const [isAddingProperty, setIsAddingProperty] = useState(false);
  const [newPropertyKey, setNewPropertyKey] = useState('');
  const [newPropertyValue, setNewPropertyValue] = useState('');

  const { data: strategies, isLoading: strategiesLoading } =
    useServersStrategies();
  const { data: customerServers } = useCustomerServers();

  const customerServer = customerServers?.find(
    (customerServer) => customerServer.id === resource.server.id
  );

  const filteredServerStrategies = strategies?.filter((strategy) => {
    if (strategy.supported_server_id !== customerServer?.supported_server_id) {
      return false;
    }

    if (resourceType === 'source' && strategy.type === 'read') {
      return true;
    }

    if (resourceType === 'target' && strategy.type === 'write') {
      return true;
    }

    return false;
  });

  // Precalculate which tabs to display and their width classes
  const availableTabs = [
    { key: 'fields', label: 'Fields', value: 'fields', columnName: 'Fields' },
    {
      key: 'properties',
      label: 'Resource Properties',
      value: 'properties',
      columnName: 'Resource Properties',
    },
    {
      key: 'server',
      label: 'Server Properties',
      value: 'server',
      columnName: 'Server Properties',
    },
  ];

  const visibleTabs = availableTabs.filter(
    (tab) => {
      // For SourceRetrieval behavior, show Fields and Resource Properties tabs
      if (behaviorType === 'SourceRetrieval') {
        return tab.key === 'fields' || tab.key === 'properties';
      }
      // For TargetInsertUpdate behavior, show Fields and Resource Properties tabs
      if (behaviorType === 'TargetInsertUpdate') {
        return tab.key === 'fields' || tab.key === 'properties';
      }
      return !columns || columns.includes(tab.columnName);
    }
  );

  const tabWidthClass =
    visibleTabs.length == 1 ? 'w-full' : `w-1/${visibleTabs.length}`;

  const formatServerType = (type: string): string => {
    return type.charAt(0).toUpperCase() + type.slice(1);
  };

  const handleSaveResource = (): void => {
    if (resourceType === 'source') {
      updateSourceResource(resource);
    } else {
      updateTargetResource(resource);
    }
  };

  const handleAddField = (): void => {
    const updatedFields = [...editedResource.fields, newField];
    const updatedResource = {
      ...editedResource,
      fields: updatedFields,
    };
    setEditedResource(updatedResource);
    // Immediately persist the change so the table and preview update
    if (resourceType === 'source') {
      updateSourceResource(updatedResource);
    } else {
      updateTargetResource(updatedResource);
    }
    setNewField({
      name: '',
      dataType: 'String',
      isNullable: false,
      ...(resourceType === 'source' ? { expression: '' } : {}),
    });
    setIsAddingField(false);
  };

  const handleEditField = (): void => {
    if (currentFieldIndex !== null) {
      const updatedFields = [...editedResource.fields];
      updatedFields[currentFieldIndex] = newField;
      const updatedResource = {
        ...editedResource,
        fields: updatedFields,
      };
      setEditedResource(updatedResource);
      // Immediately persist the change so the table and preview update
      if (resourceType === 'source') {
        updateSourceResource(updatedResource);
      } else {
        updateTargetResource(updatedResource);
      }
      setIsEditingField(false);
    }
  };

  const handleDeleteField = (index: number): void => {
    const updatedFields = editedResource.fields.filter((_, i) => i !== index);
    setEditedResource({
      ...editedResource,
      fields: updatedFields,
    });
  };

  const openEditFieldDialog = (index: number): void => {
    setCurrentFieldIndex(index);
    setNewField({ ...editedResource.fields[index] });
    setIsEditingField(true);
  };

  const handleAddProperty = (): void => {
    if (newPropertyKey.trim() === '') return;

    const updatedResource = {
      ...resource,
      resourceProperties: {
        ...resource.resourceProperties,
        [newPropertyKey]: newPropertyValue,
      },
    };

    setEditedResource(updatedResource);
    
    // Immediately persist the change so the table updates
    if (resourceType === 'source') {
      updateSourceResource(updatedResource);
    } else {
      updateTargetResource(updatedResource);
    }

    setNewPropertyKey('');
    setNewPropertyValue('');
    setIsAddingProperty(false);
  };

  const handleRemoveProperty = (key: string): void => {
    const updatedProperties = { ...resource.resourceProperties };
    delete updatedProperties[key];

    const updatedResource = {
      ...resource,
      resourceProperties: updatedProperties,
    };

    setEditedResource(updatedResource);
    
    // Immediately persist the change so the table updates
    if (resourceType === 'source') {
      updateSourceResource(updatedResource);
    } else {
      updateTargetResource(updatedResource);
    }
  };

  return (
    <Card className="mb-6">
      {(behaviorType === 'SourceRetrieval' || behaviorType === 'TargetInsertUpdate') && (
      <CardHeader className="flex flex-row items-center justify-between bg-white border-b">
        <CardTitle className="text-secondary">
          {resourceType === 'source' ? 'Source Resource' : 'Target Resource'}
        </CardTitle>
      </CardHeader>
      )}
      <CardContent className="bg-white">
          {(behaviorType === 'SourceRetrieval' || behaviorType === 'TargetInsertUpdate') && (
        <div className="grid grid-cols-2 gap-4 mb-4 pt-6">
          <div>
            <Label className="text-sm font-medium mb-1">Resource Name</Label>
            <div className="mt-2">
              <Input
                value={resource.resourceName}
                onChange={(e) => {
                  const updatedResource = {
                    ...resource,
                    resourceName: e.target.value,
                  };
                  if (resourceType === 'source') {
                    updateSourceResource(updatedResource);
                  } else {
                    updateTargetResource(updatedResource);
                  }
                }}
              />
            </div>
          </div>
          <div>
            <Label className="text-sm font-medium mb-1">Strategy</Label>
            <div className="flex items-center gap-2 mt-2">
              {strategiesLoading && (
                <div className="px-3 py-2 text-gray-500 text-sm">
                  Loading strategies...
                </div>
              )}
              {!strategiesLoading &&
                (!filteredServerStrategies ||
                  filteredServerStrategies.length === 0) && (
                  <div className="px-3 py-2 text-gray-500 text-sm">
                    No strategies available
                  </div>
                )}
              {filteredServerStrategies &&
                filteredServerStrategies.length > 0 && (
                  <Select
                    value={resource.strategy}
                    onValueChange={(value) => {
                      const updatedResource = { ...resource, strategy: value };
                      if (resourceType === 'source') {
                        updateSourceResource(updatedResource);
                      } else {
                        updateTargetResource(updatedResource);
                      }
                    }}
                  >
                    <SelectTrigger>
                      <SelectValue placeholder="Select strategy" />
                    </SelectTrigger>
                    <SelectContent className="bg-white">
                      {filteredServerStrategies.map((strategy) => (
                        <SelectItem key={strategy.id} value={strategy.path}>
                          {strategy.name}
                        </SelectItem>
                      ))}
                    </SelectContent>
                  </Select>
                )}
            </div>
          </div>
          <div>
            <Label className="text-sm font-medium mb-1">Server Name</Label>
            <Input
              value={resource.server.name}
              readOnly
              className="text-sm bg-gray-100 mt-2"
            />
          </div>
          <div>
            <Label className="text-sm font-medium mb-1">Server Type</Label>
            <Input
              value={formatServerType(resource.server.type)}
              readOnly
              className="text-sm bg-gray-100 mt-2"
            />
          </div>
        </div>
        )}

        <Tabs defaultValue={visibleTabs[0]?.value || 'fields'}>
          {(behaviorType === 'SourceRetrieval' || behaviorType === 'TargetInsertUpdate') && (
          <TabsList className="mb-4 bg-gray-100 flex w-full justify-center">
            {visibleTabs.map((tab) => (
              <TabsTrigger
                key={tab.key}
                value={tab.value}
                className={`${tabWidthClass} data-[state=active]:bg-primary data-[state=active]:text-white`}
              >
                {tab.label}
              </TabsTrigger>
            ))}
          </TabsList>
          )}
          {visibleTabs.some((tab) => tab.value === 'fields') && (
            <TabsContent value="fields">
              <div className="flex justify-between items-center mb-4">
                <h3 className="text-sm font-medium">Fields</h3>
                <Button
                  size="sm"
                  onClick={() => {
                    setEditedResource(resource);
                    setNewField({
                      name: '',
                      dataType: 'String',
                      isNullable: false,
                      ...(resourceType === 'source' ? { expression: '' } : {}),
                    });
                    setIsAddingField(true);
                  }}
                  className="bg-primary hover:bg-primary/90"
                >
                  <Plus className="mr-2 h-4 w-4" />
                  Add Field
                </Button>
              </div>
              <div className="rounded-md border">
                <Table>
                  <TableHeader className="bg-gray-100">
                    <TableRow>
                      <TableHead>Name</TableHead>
                      {resourceType === 'source' && behaviorType === 'Transformation' && (
                        <TableHead>Expression</TableHead>
                      )}
                      <TableHead>Data Type</TableHead>
                      <TableHead>Nullable</TableHead>
                      <TableHead className="w-[100px]">Actions</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {resource.fields
                      .filter((field) => {
                        // For Transformation behavior, only show fields with non-empty expressions
                        if (
                          behaviorType === 'Transformation' &&
                          resourceType === 'source'
                        ) {
                          return (
                            (field as SourceField).expression &&
                            (field as SourceField).expression.trim() !== ''
                          );
                        }
                        return true;
                      })
                      .map((field) => {
                        const fieldIndex = resource.fields.findIndex(
                          (f) => f === field
                        );
                        return (
                          <TableRow key={fieldIndex}>
                            <TableCell>{field.name}</TableCell>
                            {resourceType === 'source' && behaviorType === 'Transformation' && (
                              <TableCell
                                className="truncate"
                                title={(field as SourceField).expression || ''}
                              >
                                {(field as SourceField).expression || ''}
                              </TableCell>
                            )}
                            <TableCell>
                              {dataTypeLabel(field.dataType)}
                            </TableCell>
                            <TableCell>
                              {field.isNullable ? 'Yes' : 'No'}
                            </TableCell>
                            <TableCell>
                              <div className="flex space-x-2">
                                <Button
                                  variant="ghost"
                                  size="icon"
                                  onClick={() => {
                                    setEditedResource(resource);
                                    setCurrentFieldIndex(fieldIndex);
                                    setNewField({
                                      ...resource.fields[fieldIndex],
                                    });
                                    setIsEditingField(true);
                                  }}
                                >
                                  <Edit className="h-4 w-4 text-secondary" />
                                  <span className="sr-only">Edit</span>
                                </Button>
                                <Button
                                  variant="ghost"
                                  size="icon"
                                  onClick={() => {
                                    const updatedResource = { ...resource };
                                    updatedResource.fields =
                                      updatedResource.fields.filter(
                                        (_, i) => i !== fieldIndex
                                      );
                                    if (resourceType === 'source') {
                                      updateSourceResource(updatedResource);
                                    } else {
                                      updateTargetResource(updatedResource);
                                    }
                                  }}
                                >
                                  <Trash2 className="h-4 w-4 text-secondary" />
                                  <span className="sr-only">Delete</span>
                                </Button>
                              </div>
                            </TableCell>
                          </TableRow>
                        );
                      })}
                    {(() => {
                      const filteredFields = resource.fields.filter((field) => {
                        if (
                          behaviorType === 'Transformation' &&
                          resourceType === 'source'
                        ) {
                          return (
                            (field as SourceField).expression &&
                            (field as SourceField).expression.trim() !== ''
                          );
                        }
                        return true;
                      });

                      return (
                        filteredFields.length === 0 && (
                          <TableRow>
                            <TableCell
                              colSpan={resourceType === 'source' && behaviorType === 'Transformation' ? 5 : 4}
                              className="text-center text-muted-foreground py-6"
                            >
                              {behaviorType === 'Transformation' &&
                              resourceType === 'source'
                                ? 'No fields with expressions found.'
                                : 'No fields found.'}
                            </TableCell>
                          </TableRow>
                        )
                      );
                    })()}
                  </TableBody>
                </Table>
              </div>
            </TabsContent>
          )}

          {visibleTabs.some((tab) => tab.value === 'properties') && (
            <TabsContent value="properties">
              <div className="flex justify-between items-center mb-4">
                <h3 className="text-sm font-medium">Resource Properties</h3>
                <Button
                  size="sm"
                  onClick={() => {
                    setEditedResource(resource);
                    setNewPropertyKey('');
                    setNewPropertyValue('');
                    setIsAddingProperty(true);
                  }}
                  className="bg-primary hover:bg-primary/90"
                >
                  <Plus className="mr-2 h-4 w-4" />
                  Add Property
                </Button>
              </div>
              <div className="rounded-md border">
                <Table>
                  <TableHeader className="bg-gray-100">
                    <TableRow>
                      <TableHead>Key</TableHead>
                      <TableHead>Value</TableHead>
                      <TableHead className="w-[100px]">Actions</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {Object.entries(resource.resourceProperties).map(
                      ([key, value]) => (
                        <TableRow key={key}>
                          <TableCell>{key}</TableCell>
                          <TableCell>{String(value)}</TableCell>
                          <TableCell>
                            <Button
                              variant="ghost"
                              size="icon"
                              onClick={() => {
                                const updatedResource = { ...resource };
                                const rest = { ...updatedResource.resourceProperties };
                                delete rest[key];
                                updatedResource.resourceProperties = rest;
                                if (resourceType === 'source') {
                                  updateSourceResource(updatedResource);
                                } else {
                                  updateTargetResource(updatedResource);
                                }
                              }}
                            >
                              <Trash2 className="h-4 w-4 text-secondary" />
                              <span className="sr-only">Delete</span>
                            </Button>
                          </TableCell>
                        </TableRow>
                      )
                    )}
                    {Object.keys(resource.resourceProperties).length === 0 && (
                      <TableRow>
                        <TableCell
                          colSpan={3}
                          className="text-center text-muted-foreground py-6"
                        >
                          No properties found.
                        </TableCell>
                      </TableRow>
                    )}
                  </TableBody>
                </Table>
              </div>
            </TabsContent>
          )}

          {visibleTabs.some((tab) => tab.value === 'server') && (
            <TabsContent value="server">
              <div className="flex justify-between items-center mb-4">
                <h3 className="text-sm font-medium">Server Properties</h3>
              </div>
              <div className="rounded-md border ">
                <Table>
                  <TableHeader className="bg-gray-100">
                    <TableRow>
                      <TableHead>Key</TableHead>
                      <TableHead>Value</TableHead>
                    </TableRow>
                  </TableHeader>
                  <TableBody>
                    {Object.entries(resource.server.connectionDetails).map(
                      ([key, value]) => (
                        <TableRow key={key}>
                          <TableCell>{key}</TableCell>
                          <TableCell>{String(value)}</TableCell>
                        </TableRow>
                      )
                    )}
                    {Object.keys(resource.server.connectionDetails).length ===
                      0 && (
                      <TableRow>
                        <TableCell
                          colSpan={2}
                          className="text-center text-muted-foreground py-6"
                        >
                          No server properties found.
                        </TableCell>
                      </TableRow>
                    )}
                  </TableBody>
                </Table>
              </div>
            </TabsContent>
          )}
        </Tabs>
      </CardContent>

      <Dialog open={isEditingResource} onOpenChange={setIsEditingResource}>
        <DialogContent className="max-w-4xl bg-white border shadow-lg">
          <DialogHeader>
            <DialogTitle>
              Edit {resourceType === 'source' ? 'Source' : 'Target'} Resource
            </DialogTitle>
          </DialogHeader>
          <div className="grid gap-4 py-4">
            <Tabs defaultValue="basic">
              <TabsList className="mb-4 bg-gray-100">
                <TabsTrigger
                  value="basic"
                  className="data-[state=active]:bg-primary data-[state=active]:text-white"
                >
                  Basic Info
                </TabsTrigger>
                <TabsTrigger
                  value="fields"
                  className="data-[state=active]:bg-primary data-[state=active]:text-white"
                >
                  Fields
                </TabsTrigger>
                <TabsTrigger
                  value="properties"
                  className="data-[state=active]:bg-primary data-[state=active]:text-white"
                >
                  Resource Properties
                </TabsTrigger>
              </TabsList>

              <TabsContent value="basic">
                <div className="grid grid-cols-2 gap-4">
                  <div className="space-y-2 col-span-2">
                    <label className="text-sm font-medium">Resource Name</label>
                    <Input
                      value={editedResource.resourceName}
                      onChange={(e) =>
                        setEditedResource({
                          ...editedResource,
                          resourceName: e.target.value,
                        })
                      }
                    />
                  </div>
                  <div className="space-y-2 col-span-2">
                    <label className="text-sm font-medium">Strategy</label>
                    <Input
                      value={editedResource.strategy}
                      onChange={(e) =>
                        setEditedResource({
                          ...editedResource,
                          strategy: e.target.value,
                        })
                      }
                    />
                  </div>
                </div>
              </TabsContent>

              <TabsContent value="fields">
                <div className="space-y-4">
                  <div className="flex justify-between items-center">
                    <h3 className="text-sm font-medium">Fields</h3>
                    <Button
                      size="sm"
                      onClick={() => {
                        setNewField({
                          name: '',
                          dataType: 'String',
                          isNullable: false,
                        });
                        setIsAddingField(true);
                      }}
                      className="bg-primary hover:bg-primary/90"
                    >
                      <Plus className="mr-2 h-4 w-4" />
                      Add Field
                    </Button>
                  </div>

                  <div className="rounded-md border ">
                    <Table>
                      <TableHeader className="bg-gray-100">
                        <TableRow>
                          <TableHead>Name</TableHead>
                          <TableHead>Data Type</TableHead>
                          <TableHead>Nullable</TableHead>
                          <TableHead className="w-[100px]">Actions</TableHead>
                        </TableRow>
                      </TableHeader>
                      <TableBody>
                        {editedResource.fields.map((field, index) => (
                          <TableRow key={index}>
                            <TableCell>{field.name}</TableCell>
                            <TableCell>
                              {dataTypeLabel(field.dataType)}
                            </TableCell>
                            <TableCell>
                              {field.isNullable ? 'Yes' : 'No'}
                            </TableCell>
                            <TableCell>
                              <div className="flex space-x-2">
                                <Button
                                  variant="ghost"
                                  size="icon"
                                  onClick={() => openEditFieldDialog(index)}
                                >
                                  <Edit className="h-4 w-4 text-secondary" />
                                  <span className="sr-only">Edit</span>
                                </Button>
                                <Button
                                  variant="ghost"
                                  size="icon"
                                  onClick={() => handleDeleteField(index)}
                                >
                                  <Trash2 className="h-4 w-4 text-secondary" />
                                  <span className="sr-only">Delete</span>
                                </Button>
                              </div>
                            </TableCell>
                          </TableRow>
                        ))}
                        {editedResource.fields.length === 0 && (
                          <TableRow>
                            <TableCell
                              colSpan={5}
                              className="text-center text-muted-foreground py-6"
                            >
                              No fields found. Add your first field.
                            </TableCell>
                          </TableRow>
                        )}
                      </TableBody>
                    </Table>
                  </div>
                </div>
              </TabsContent>

              <TabsContent value="properties">
                <div className="space-y-4">
                  <div className="flex justify-between items-center">
                    <h3 className="text-sm font-medium">Resource Properties</h3>
                    <Button
                      size="sm"
                      onClick={() => {
                        setNewPropertyKey('');
                        setNewPropertyValue('');
                        setIsAddingProperty(true);
                      }}
                      className="bg-primary hover:bg-primary/90"
                    >
                      <Plus className="mr-2 h-4 w-4" />
                      Add Property
                    </Button>
                  </div>

                  <div className="rounded-md border ">
                    <Table>
                      <TableHeader className="bg-gray-100">
                        <TableRow>
                          <TableHead>Key</TableHead>
                          <TableHead>Value</TableHead>
                          <TableHead className="w-[100px]">Actions</TableHead>
                        </TableRow>
                      </TableHeader>
                      <TableBody>
                        {Object.entries(editedResource.resourceProperties).map(
                          ([key, value]) => (
                            <TableRow key={key}>
                              <TableCell>{key}</TableCell>
                              <TableCell>{String(value)}</TableCell>
                              <TableCell>
                                <Button
                                  variant="ghost"
                                  size="icon"
                                  onClick={() => handleRemoveProperty(key)}
                                >
                                  <Trash2 className="h-4 w-4 text-secondary" />
                                  <span className="sr-only">Delete</span>
                                </Button>
                              </TableCell>
                            </TableRow>
                          )
                        )}
                        {Object.keys(editedResource.resourceProperties)
                          .length === 0 && (
                          <TableRow>
                            <TableCell
                              colSpan={3}
                              className="text-center text-muted-foreground py-6"
                            >
                              No properties found. Add your first property.
                            </TableCell>
                          </TableRow>
                        )}
                      </TableBody>
                    </Table>
                  </div>
                </div>
              </TabsContent>
            </Tabs>

            <Button
              onClick={handleSaveResource}
              className="bg-primary hover:bg-primary/90"
            >
              Save Changes
            </Button>
          </div>
        </DialogContent>
      </Dialog>

      <Dialog open={isAddingField} onOpenChange={setIsAddingField}>
        <DialogContent className="sm:max-w-[800px] bg-white border shadow-lg max-h-[90vh] flex flex-col">
          <DialogHeader>
            <DialogTitle>
              {isEditingField ? 'Edit Field' : 'Add New Field'}
            </DialogTitle>
          </DialogHeader>
          <div className="grid gap-4 py-4 overflow-y-auto flex-grow px-2 custom-scrollbar">
            <div className="space-y-2">
              <label className="text-sm font-medium">Field Name</label>
              <Input
                placeholder="Field name"
                value={newField.name}
                onChange={(e) =>
                  setNewField({ ...newField, name: e.target.value })
                }
                className={
                  !newField.name && isAddingField ? 'border-red-500' : ''
                }
              />
              {!newField.name && isAddingField && (
                <p className="text-sm text-red-500">Field name is required</p>
              )}
            </div>
            <div className="space-y-2">
              <label className="text-sm font-medium">Data Type</label>
              <Select
                value={newField.dataType}
                onValueChange={(value) =>
                  setNewField({ ...newField, dataType: value as DataType })
                }
              >
                <SelectTrigger>
                  <SelectValue placeholder="Data type" />
                </SelectTrigger>
                <SelectContent className="bg-white">
                  {DATA_TYPE_OPTIONS.map((option) => (
                    <SelectItem key={option.value} value={option.value}>
                      {option.label}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
            <div className="space-y-2">
              <div className="flex items-center space-x-2">
                <Checkbox
                  id="isNullable-add"
                  checked={newField.isNullable || false}
                  onCheckedChange={(checked) =>
                    setNewField({ ...newField, isNullable: !!checked })
                  }
                />
                <label htmlFor="isNullable-add" className="text-sm font-medium">
                  Allow null values
                </label>
              </div>
            </div>
            {resourceType === 'source' && behaviorType === 'Transformation' && (
              <div className="space-y-2">
                <label className="text-sm font-medium">Expression</label>
                <ExpressionEditor
                  sourceFields={resource.fields}
                  expression={(newField as SourceField).expression || ''}
                  onExpressionChange={(expression) =>
                    setNewField({ ...newField, expression } as SourceField)
                  }
                />
              </div>
            )}
          </div>
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => setIsAddingField(false)}
            >
              Cancel
            </Button>
            <Button
              onClick={handleAddField}
              className="bg-primary hover:bg-primary/90"
              disabled={!newField.name}
            >
              Add Field
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <Dialog open={isEditingField} onOpenChange={setIsEditingField}>
        <DialogContent className="sm:max-w-[800px] bg-white border shadow-lg max-h-[90vh] flex flex-col">
          <DialogHeader>
            <DialogTitle>Edit Field</DialogTitle>
          </DialogHeader>
          <div className="grid gap-4 py-4 overflow-y-auto flex-grow px-2 custom-scrollbar">
            <div className="space-y-2">
              <label className="text-sm font-medium">Field Name</label>
              <Input
                placeholder="Field name"
                value={newField.name}
                onChange={(e) =>
                  setNewField({ ...newField, name: e.target.value })
                }
                className={
                  !newField.name && isEditingField ? 'border-red-500' : ''
                }
              />
              {!newField.name && isEditingField && (
                <p className="text-sm text-red-500">Field name is required</p>
              )}
            </div>
            <div className="space-y-2">
              <label className="text-sm font-medium">Data Type</label>
              <Select
                value={newField.dataType}
                onValueChange={(value) =>
                  setNewField({ ...newField, dataType: value as DataType })
                }
              >
                <SelectTrigger>
                  <SelectValue placeholder="Data type" />
                </SelectTrigger>
                <SelectContent className="bg-white">
                  {DATA_TYPE_OPTIONS.map((option) => (
                    <SelectItem key={option.value} value={option.value}>
                      {option.label}
                    </SelectItem>
                  ))}
                </SelectContent>
              </Select>
            </div>
            <div className="space-y-2">
              <div className="flex items-center space-x-2">
                <Checkbox
                  id="isNullable-edit"
                  checked={newField.isNullable || false}
                  onCheckedChange={(checked) =>
                    setNewField({ ...newField, isNullable: !!checked })
                  }
                />
                <label htmlFor="isNullable-edit" className="text-sm font-medium">
                  Allow null values
                </label>
              </div>
            </div>
            {resourceType === 'source' && behaviorType === 'Transformation' && (
              <div className="space-y-2">
                <label className="text-sm font-medium">Expression</label>
                <ExpressionEditor
                  sourceFields={resource.fields}
                  expression={(newField as SourceField).expression || ''}
                  onExpressionChange={(expression) =>
                    setNewField({ ...newField, expression } as SourceField)
                  }
                />
              </div>
            )}
          </div>
          <DialogFooter>
            <Button
              type="button"
              variant="outline"
              onClick={() => setIsEditingField(false)}
            >
              Cancel
            </Button>
            <Button
              onClick={handleEditField}
              className="bg-primary hover:bg-primary/90"
              disabled={!newField.name}
            >
              Save Changes
            </Button>
          </DialogFooter>
        </DialogContent>
      </Dialog>

      <Dialog open={isAddingProperty} onOpenChange={setIsAddingProperty}>
        <DialogContent className="bg-white border shadow-lg max-h-[70vh] flex flex-col">
          <DialogHeader>
            <DialogTitle>Add Resource Property</DialogTitle>
          </DialogHeader>
          <div className="grid gap-4 py-4 overflow-y-auto flex-grow px-2 custom-scrollbar">
            <div className="space-y-2">
              <label className="text-sm font-medium">Property Key</label>
              <Input
                placeholder="Property key"
                value={newPropertyKey}
                onChange={(e) => setNewPropertyKey(e.target.value)}
                className={
                  !newPropertyKey.trim() && isAddingProperty
                    ? 'border-red-500'
                    : ''
                }
              />
              {!newPropertyKey.trim() && isAddingProperty && (
                <p className="text-sm text-red-500">Property key is required</p>
              )}
            </div>
            <div className="space-y-2">
              <label className="text-sm font-medium">Property Value</label>
              <Input
                placeholder="Property value"
                value={newPropertyValue}
                onChange={(e) => setNewPropertyValue(e.target.value)}
              />
            </div>
            <Button
              onClick={handleAddProperty}
              className="bg-primary hover:bg-primary/90"
              disabled={!newPropertyKey.trim()}
            >
              Add Property
            </Button>
          </div>
        </DialogContent>
      </Dialog>
    </Card>
  );
}
