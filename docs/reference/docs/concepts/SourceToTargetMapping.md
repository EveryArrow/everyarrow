---
sidebar_position: 8
title: SourceToTargetMapping
---

# SourceToTargetMapping

The **SourceToTargetMapping** class represents a mapping between a **source field** and a **target field** in a pipeline.  
Mappings may be direct (fieldA → fieldA), involve **renaming or type changes**, or include **transformational expressions** using the **Data Expression Analyst Language (DEAL)**.

---

## JSON Shape (Canonical)

```json
{
  "sourceField": { /* Field */ },
  "targetField": { /* Field */ }
}
```

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `sourceField` | [Field](./Field.md) | ✓ | The originating field from the source resource. |
| `targetField` | [Field](./Field.md) | ✓ | The destination field in the target resource. |

---

## Relationships

- **Parent:** [PipelineMetadata](./PipelineMetadata.md) (used in defining field‑level mappings between resources)  
- **Children:** [Field](./Field.md)  
- **Related Concepts:** [ExpressionField](./ExpressionField.md), DEAL language

---

## Examples

<details>
<summary>Direct mapping</summary>

```json
{
  "sourceField": { "name": "id", "dataType": "Integer" },
  "targetField": { "name": "id", "dataType": "Integer" }
}
```
</details>

<details>
<summary>Rename + type change</summary>

```json
{
  "sourceField": { "name": "age", "dataType": "Integer" },
  "targetField": { "name": "age_string", "dataType": "String" }
}
```
</details>

<details>
<summary>Transformational expression (DEAL)</summary>

```json
{
  "sourceField": { "name": "birth_date", "dataType": "Date" },
  "targetField": { "name": "age_in_years", "dataType": "Integer", "expression": "YEAR(CURRENT_DATE) - YEAR(birth_date)" }
}
```
</details>

---

## Validation Rules

- Both `sourceField` and `targetField` must be defined.  
- Types should be compatible or explicitly converted.  
- Transformational mappings may use inline expressions or DEAL functions.  

---

## Changelog

- **v1.0.0** — Added SourceToTargetMapping class doc
