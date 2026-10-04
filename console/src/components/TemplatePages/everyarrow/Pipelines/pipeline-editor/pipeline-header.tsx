

import { Card, CardContent, CardHeader, CardTitle } from "../../../../card"
import { Input } from "../../../../input"
import { Label } from "../../../../label"
import { usePipelineStore } from "./store"

export function PipelineHeader() {
  const { metadata, updatePipelineHeader } = usePipelineStore()

  return (
    <Card className="mb-6">
      <CardHeader className="flex flex-row items-center justify-between bg-white border-b">
        <CardTitle className="text-secondary">Pipeline Information</CardTitle>
      </CardHeader>
      <CardContent className="grid gap-6 md:grid-cols-2 bg-white pt-6">
        <div className="space-y-2">
          <Label htmlFor="id">Pipeline ID</Label>
          <Input id="id" value={metadata.id ?? ''} readOnly className="bg-gray-100" />
        </div>
        <div className="space-y-2">
          <Label htmlFor="shortName">Pipeline Name</Label>
          <Input
            id="shortName"
            value={metadata.shortName ?? ''}
            onChange={(e) => updatePipelineHeader(e.target.value, metadata.templateType)}
          />
        </div>
        <div className="space-y-2">
          <Label htmlFor="templateType">Template Type</Label>
          <Input
            id="templateType"
            value={metadata.templateType ?? ''}
            readOnly
            className="bg-gray-100"
          />
        </div>
      </CardContent>
    </Card>
  )
}
