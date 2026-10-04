---
sidebar_position: 8
title: Field
---

# Field

The **Field** class represents a **key that points to a data location** within a [Resource](./resource.md).  
- For a CSV or Database, it maps to a column.  
- For JSON, it maps to a property.  

Fields define the schema of resources and are fundamental to pipeline mappings, transformations, and validations.

---

## JSON Shape (Canonical)

```json
{
  "name": "string",
  "dataType": "DataType",
  "description": "string",
  "isNullable": false
}
```

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `name` | string | ✓ | Name of the field (column, property, or attribute identifier). |
| `dataType` | enum([DataType](./datatype.md)) | ✓ | Canonical type of the field value (`String`, `Integer`, `Decimal`, `Boolean`, etc.). |
| `description` | string |  | Human-readable meaning or documentation for the field. |
| `isNullable` | boolean | ✓ | Whether the field allows null values (default = false). |

---

## Relationships

- **Parent:** [Resource](./resource.md)  
- **Children:** [ExpressionField](./ExpressionField.md)  
- **Related Concepts:** [DataType](./datatype.md), [Source-to-Target Mapping](./SourceToTargetMapping.md)

---

## Examples

<details>
<summary>Simple string field</summary>

```json
{
  "name": "firstName",
  "dataType": "String",
  "description": "The customer's first name",
  "isNullable": false
}
```
</details>

<details>
<summary>Nullable decimal field</summary>

```json
{
  "name": "discountAmount",
  "dataType": "Decimal",
  "description": "Discount applied in USD",
  "isNullable": true
}
```
</details>

---

## Validation Rules

- `name` and `dataType` are required.  
- `isNullable` defaults to `false` if not explicitly set.  
- `description` is optional but recommended for clarity and governance.  

---

## Changelog

- **v1.0.0** — Added Field class doc
