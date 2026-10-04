---
sidebar_position: 7
title: Behavior
---

# Behavior

The **Behavior** class represents a reusable unit of work that can be included in a pipeline.  
Behaviors are akin to *droppable widgets* in a visual programming system. They encapsulate one of the defined [BehaviorType](./BehaviorType.md) enums and may be linked to both native and external ETL/workflow systems (Informatica, NiFi, SSIS, Airflow).

---

## JSON Shape (Canonical)

```json
{
  "name": "string",
  "behaviorType": "BehaviorType",
  "properties": { "key": "value" },
  "description": "string"
}
```

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `name` | string | ✓ | Name of the behavior instance. |
| `behaviorType` | enum([BehaviorType](./BehaviorType.md)) | ✓ | The type of the behavior, chosen from the BehaviorType enum. |
| `properties` | object (map[string,string]) |  | Arbitrary key-value properties passed to configure the behavior at runtime. |
| `description` | string |  | Human-readable description of the behavior. |

---

## Relationships

- **Parent:** Pipeline Metadata  
- **Children:** *(none)*  
- **Related Concepts:** [BehaviorType](./BehaviorType.md), [StageType](./StageType.md)

---

## Examples

<details>
<summary>Simple Source Retrieval</summary>

```json
{
  "name": "ReadFromPostgres",
  "behaviorType": "SourceRetrieval",
  "properties": {
    "fetchSize": "1000"
  },
  "description": "Reads records from PostgreSQL using cursor fetch"
}
```
</details>

<details>
<summary>Masking behavior with custom rule</summary>

```json
{
  "name": "MaskPIIEmails",
  "behaviorType": "Masking",
  "properties": {
    "strategy": "emailMask"
  },
  "description": "Apply email masking to protect PII"
}
```
</details>

<details>
<summary>External Widget reference</summary>

```json
{
  "name": "CallExternalETL",
  "behaviorType": "ExternalWidget",
  "properties": {
    "tool": "NiFi",
    "templateId": "customerLoadFlow"
  },
  "description": "Calls an external NiFi template for execution"
}
```
</details>

---

## Validation Rules

- `name` and `behaviorType` are required.  
- `behaviorType` must be one of the valid [BehaviorType](./BehaviorType.md) values.  
- `properties` keys should be unique.  
- `description` should not exceed documentation size limits (for readability).  

---

## Changelog

- **v1.0.0** — Added Behavior class doc
