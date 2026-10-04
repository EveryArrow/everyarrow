---
sidebar_position: 14
title: ResourceDependencyMapping
---

# ResourceDependencyMapping

The **ResourceDependencyMapping** class models the **dependencies between resources** in a pipeline.  
It is used during orchestration to ensure that dependent resources are processed **in the correct order**, respecting upstream/downstream relationships.

---

## JSON Shape (Canonical)

```json
{
  "resource": { /* Resource */ },
  "dependencies": [ /* Resource[] */ ]
}
```

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `resource` | [Resource](./resource.md) | ✓ | The primary resource being tracked. |
| `dependencies[]` | array([Resource](./resource.md)) |  | List of resources that must be processed before the primary resource. |

---

## Relationships

- **Parent:** Orchestration metadata  
- **Children:** [Resource](./resource.md)  
- **Related Concepts:** [PipelineMetadataDependency](./PipelineMetadataDependency.md), [PipelineMetadataGroup](./PipelineMetadataGroup.md)

---

## Examples

<details>
<summary>Table depends on staging file</summary>

```json
{
  "resource": { "resourceName": "customer_table" },
  "dependencies": [
    { "resourceName": "staging_customers.csv" }
  ]
}
```
</details>

<details>
<summary>API depends on database + file</summary>

```json
{
  "resource": { "resourceName": "customer_api" },
  "dependencies": [
    { "resourceName": "customer_table" },
    { "resourceName": "staging_customers.csv" }
  ]
}
```
</details>

---

## Validation Rules

- `resource` is required.  
- `dependencies` may be empty but must be valid [Resource](./resource.md) objects if present.  
- Avoid circular dependencies between resources.  

---

## Changelog

- **v1.0.0** — Added ResourceDependencyMapping class doc
