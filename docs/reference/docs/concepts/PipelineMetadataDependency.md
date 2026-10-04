---
sidebar_position: 11
title: PipelineMetadataDependency
---

# PipelineMetadataDependency

The **PipelineMetadataDependency** class represents a dependency relationship between pipeline metadata objects.  
It captures whether one pipeline must complete before another starts, and whether errors in the dependency should block downstream execution.

This class is frequently used for **orchestrating multi-pipeline workflows**, where dependencies define the run order and error-tolerance strategy.

---

## JSON Shape (Canonical)

```json
{
  "pipelineMetadataId": "string",
  "dependentPipelineMetadataId": "string",
  "runOnErrors": true
}
```

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `pipelineMetadataId` | string | ✓ | ID of the pipeline metadata (the pipeline depending on another). |
| `dependentPipelineMetadataId` | string | ✓ | ID of the dependent pipeline metadata (the prerequisite pipeline). |
| `runOnErrors` | boolean | ✓ | If true, the pipeline will still run even if the dependent pipeline fails. |

---

## Relationships

- **Parent:** Pipeline Metadata  
- **Children:** *(none)*  
- **Related Concepts:** [StageType](./StageType.md), [PipelineMetadata](./PipelineMetadata.md)

---

## Examples

<details>
<summary>Strict dependency</summary>

```json
{
  "pipelineMetadataId": "customer360-daily",
  "dependentPipelineMetadataId": "load-dimensions",
  "runOnErrors": false
}
```
</details>

<details>
<summary>Tolerant dependency (run on errors)</summary>

```json
{
  "pipelineMetadataId": "customer360-daily",
  "dependentPipelineMetadataId": "log-pipeline-stats",
  "runOnErrors": true
}
```
</details>

---

## Validation Rules

- Both `pipelineMetadataId` and `dependentPipelineMetadataId` are required.  
- `runOnErrors` must be a boolean.  
- A pipeline should not depend on itself (no circular references).  

---

## Changelog

- **v1.0.0** — Added PipelineMetadataDependency class doc
