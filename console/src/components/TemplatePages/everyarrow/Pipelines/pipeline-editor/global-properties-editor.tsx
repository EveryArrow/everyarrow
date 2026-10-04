

import { useState } from "react"
import { Card, CardContent, CardHeader, CardTitle } from "../../../../card"
import { Button } from "../../../../button"
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "../../../../table"
import { Input } from "../../../../input"
import { Dialog, DialogContent, DialogHeader, DialogTitle, DialogTrigger } from "../../../../dialog"
import { Plus, Edit, Trash2 } from "lucide-react"
import { usePipelineStore } from "./store"

export function GlobalPropertiesEditor() {
  const { metadata, addGlobalProperty, deleteGlobalProperty, updateGlobalProperties } =
    usePipelineStore()

  const [isAddDialogOpen, setIsAddDialogOpen] = useState(false)
  const [isEditDialogOpen, setIsEditDialogOpen] = useState(false)
  const [currentPropertyKey, setCurrentPropertyKey] = useState<string | null>(null)
  const [newPropertyKey, setNewPropertyKey] = useState("")
  const [newPropertyValue, setNewPropertyValue] = useState("")

  const handleAddProperty = () => {
    if (newPropertyKey.trim() === "") return

    addGlobalProperty(newPropertyKey, newPropertyValue)
    setNewPropertyKey("")
    setNewPropertyValue("")
    setIsAddDialogOpen(false)
  }

  const handleEditProperty = () => {
    if (currentPropertyKey === null) return

    const updatedProperties = { ...metadata.globalProperties }

    // Remove the old key if it was changed
    if (currentPropertyKey !== newPropertyKey) {
      delete updatedProperties[currentPropertyKey]
    }

    // Add the property with the new key/value
    updatedProperties[newPropertyKey] = newPropertyValue

    updateGlobalProperties(updatedProperties)
    setIsEditDialogOpen(false)
  }

  const handleDeleteProperty = (key: string) => {
    deleteGlobalProperty(key)
  }

  const openEditDialog = (key: string, value: unknown) => {
    setCurrentPropertyKey(key)
    setNewPropertyKey(key)
    setNewPropertyValue(String(value))
    setIsEditDialogOpen(true)
  }

  return (
    <Card className="mb-6">
      <CardHeader className="flex flex-row items-center justify-between bg-white border-b">
        <CardTitle className="text-secondary">Global Properties</CardTitle>
        <Dialog open={isAddDialogOpen} onOpenChange={setIsAddDialogOpen}>
          <DialogTrigger asChild>
            <Button size="sm" className="h-8 bg-primary hover:bg-primary/90">
              <Plus className="mr-2 h-4 w-4" />
              Add Property
            </Button>
          </DialogTrigger>
          <DialogContent className="bg-white border shadow-lg">
            <DialogHeader>
              <DialogTitle>Add Global Property</DialogTitle>
            </DialogHeader>
            <div className="grid gap-4 py-4">
              <div className="space-y-2">
                <label className="text-sm font-medium">Property Key</label>
                <Input
                  placeholder="Property key"
                  value={newPropertyKey}
                  onChange={(e) => setNewPropertyKey(e.target.value)}
                  className={!newPropertyKey.trim() && isAddDialogOpen ? "border-red-500" : ""}
                />
                {!newPropertyKey.trim() && isAddDialogOpen && (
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

        <Dialog open={isEditDialogOpen} onOpenChange={setIsEditDialogOpen}>
          <DialogContent className="bg-white border shadow-lg">
            <DialogHeader>
              <DialogTitle>Edit Global Property</DialogTitle>
            </DialogHeader>
            <div className="grid gap-4 py-4">
              <div className="space-y-2">
                <label className="text-sm font-medium">Property Key</label>
                <Input
                  placeholder="Property key"
                  value={newPropertyKey}
                  onChange={(e) => setNewPropertyKey(e.target.value)}
                  className={!newPropertyKey.trim() && isEditDialogOpen ? "border-red-500" : ""}
                />
                {!newPropertyKey.trim() && isEditDialogOpen && (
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
                onClick={handleEditProperty}
                className="bg-primary hover:bg-primary/90"
                disabled={!newPropertyKey.trim()}
              >
                Save Changes
              </Button>
            </div>
          </DialogContent>
        </Dialog>
      </CardHeader>
      <CardContent className="bg-white mt-6">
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
              {Object.entries(metadata.globalProperties || {}).map(([key, value]) => (
                <TableRow key={key}>
                  <TableCell>{key}</TableCell>
                  <TableCell>{String(value)}</TableCell>
                  <TableCell>
                    <div className="flex space-x-2">
                      <Button variant="ghost" size="icon" onClick={() => openEditDialog(key, value)}>
                        <Edit className="h-4 w-4 text-secondary" />
                        <span className="sr-only">Edit</span>
                      </Button>
                      <Button variant="ghost" size="icon" onClick={() => handleDeleteProperty(key)}>
                        <Trash2 className="h-4 w-4 text-secondary" />
                        <span className="sr-only">Delete</span>
                      </Button>
                    </div>
                  </TableCell>
                </TableRow>
              ))}
              {Object.keys(metadata.globalProperties || {}).length === 0 && (
                <TableRow>
                  <TableCell colSpan={3} className="text-center text-muted-foreground py-6">
                    No global properties found. Add your first property.
                  </TableCell>
                </TableRow>
              )}
            </TableBody>
          </Table>
        </div>
      </CardContent>
    </Card>
  )
}
