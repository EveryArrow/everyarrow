---
sidebar_position: 7
title: StagedBehavior
---

# StagedBehavior

**StagedBehavior** is an abstract subclass of [Behavior](./behavior.md) that represents a task **anchored to a specific pipeline stage** ([StageType](./StageType.md)).  
When multiple staged behaviors occur in the **same stage**, they are executed in **ascending `order`** (lowest number first).

It optionally supports a `pluginReference` to identify an **external plugin** implementation.

---

## JSON Shape (Canonical)

```json
{
  "name": "string",
  "behaviorType": "BehaviorType",
  "properties": { "key": "value" },
  "description": "string",

  "pluginReference": "string",
  "order": 0,
  "stageType": "StageType"
}
```

> Inherits `name`, `behaviorType`, `properties`, and `description` from [Behavior](./behavior.md).

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `name` | string | ✓ | Inherited from [Behavior](./behavior.md). |
| `behaviorType` | enum([BehaviorType](./BehaviorType.md)) | ✓ | Inherited from `Behavior`. |
| `properties` | object(map[string,string]) |  | Inherited from `Behavior`. |
| `description` | string |  | Inherited from `Behavior`. |
| `pluginReference` | string |  | Identifier for an external plugin implementation (optional). |
| `order` | integer | ✓ | Execution order for staged behaviors **within the same stage** (ascending). |
| `stageType` | enum([StageType](./StageType.md)) | ✓ | The pipeline stage where this behavior executes. |

---

## Constructors (from source)

- `StagedBehavior(String pluginReference)` — sets only the external plugin reference.  
- `StagedBehavior(String name, BehaviorType behaviorType, Map<String,String> properties, String description, int order, StageType stageType)` — full constructor including inherited fields and stage metadata.

---

## Relationships

- **Parent:** [Behavior](./behavior.md)  
- **Related Enums:** [BehaviorType](./BehaviorType.md), [StageType](./StageType.md)

---

## Examples

<details>
<summary>Post-process masking with external plugin</summary>

```json
{
  "name": "MaskEmails",
  "behaviorType": "Masking",
  "properties": { "pattern": "email" },
  "description": "Mask PII emails before packaging",
  "pluginReference": "com.vendor.plugins.datagov.Masking",
  "order": 20,
  "stageType": "Process"
}
```
</details>

<details>
<summary>Acquire stage fetch before transform</summary>

```json
{
  "name": "FetchOrders",
  "behaviorType": "SourceRetrieval",
  "properties": { "endpoint": "/orders" },
  "description": "Pull orders from upstream API",
  "order": 10,
  "stageType": "Acquire"
}
```
</details>

> If another staged behavior also has `stageType: "Acquire"` and `order: 15`, it will run **after** `FetchOrders`.

---

## Validation Rules

- Inherits all validation from [Behavior](./behavior.md).  
- `stageType` is **required**.  
- `order` must be a non‑negative integer; execution sorts ascending within the same stage.  
- `pluginReference` is optional; if present, it should point to a resolvable plugin identifier in the runtime environment.

---

## Changelog

- **v1.0.0** — Added StagedBehavior class doc
