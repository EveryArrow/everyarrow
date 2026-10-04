---
sidebar_position: 13
title: PipelineMetadataGroup
---

# PipelineMetadataGroup

**PipelineMetadataGroup** represents a **collection of pipelines** that are orchestrated together.  
A group has its own **dependencies** (on other pipelines/groups) that apply at the **group level**, not at the individual `PipelineMetadata` level. This allows you to model run order and error‑tolerance for a *set* of pipelines, rather than embedding dependencies into each pipeline document.

---

## JSON Shape (Canonical)

```json
{
  "id": "string",
  "name": "string",
  "description": "string",
  "pipelineMetadatas": [ /* PipelineMetadata[] */ ],
  "dependencies": [ /* PipelineMetadataDependency[] */ ]
}
```

> **Note:** Dependencies are intentionally modeled **on the group** (not on `PipelineMetadata`) because they coordinate the execution of multiple pipelines as a unit.

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `id` | string | ✓ | Identifier of the pipeline metadata group. |
| `name` | string | ✓ | Human‑readable name of the group. |
| `description` | string |  | Purpose/notes for this group of pipelines. |
| `pipelineMetadatas[]` | array([PipelineMetadata](./PipelineMetadata.md)) |  | Pipelines that belong to this group. |
| `dependencies[]` | array([PipelineMetadataDependency](./PipelineMetadataDependency.md)) |  | Group‑scoped dependencies that control orchestration/order. |

---

## Relationships

- **Parent:** *(none)*  
- **Children:** [PipelineMetadata](./PipelineMetadata.md), [PipelineMetadataDependency](./PipelineMetadataDependency.md)  
- **Related Concepts:** [PipelineMetadata](./PipelineMetadata.md)

---

## Examples

<details>
<summary>Group with two pipelines and an upstream dependency</summary>

```json
{
  "id": "grp-customer-daily",
  "name": "Customer Daily Group",
  "description": "Runs daily customer loads and aggregates",
  "pipelineMetadatas": [
    { "pipelineId": "load-customers" },
    { "pipelineId": "build-customer-aggregates" }
  ],
  "dependencies": [
    {
      "pipelineMetadataId": "grp-customer-daily",
      "dependentPipelineMetadataId": "load-dimensions",
      "runOnErrors": false
    }
  ]
}
```
</details>

---

## Validation Rules

- `id` and `name` are required.  
- `pipelineMetadatas` should contain **at least one** pipeline.  
- Dependencies must refer to valid pipeline IDs or groups recognized by the orchestrator.  
- Avoid cycles among groups and pipelines.  

---

## Changelog

- **v1.0.0** — Added PipelineMetadataGroup class doc
