---
sidebar_position: 15
title: ExpressionField
---

# ExpressionField

The **ExpressionField** class extends [Field](./Field.md) to allow **expressions** to be used as fields in a pipeline.  
This is useful when a field’s value is derived from a calculation, transformation, or constant expression rather than directly mapped from a source.

---

## JSON Shape (Canonical)

```json
{
  "name": "string",
  "dataType": "DataType",
  "isNullable": true,
  "expression": "string"
}
```

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `name` | string | ✓ | The name of the field. |
| `dataType` | enum([DataType](./datatype.md)) | ✓ | The data type of the field. |
| `isNullable` | boolean |  | Whether the field allows null values (inherited from [Field](./Field.md)). |
| `expression` | string | ✓ | Expression used to derive the field value. |

---

## Relationships

- **Parent:** [Field](./Field.md)  
- **Children:** *(none)*  
- **Related Concepts:** [DataType](./datatype.md), [Source-to-Target Mapping](./SourceToTargetMapping.md)

---

## Examples

<details>
<summary>Derived field from two source columns</summary>

```json
{
  "name": "fullName",
  "dataType": "String",
  "isNullable": false,
  "expression": "firstName || ' ' || lastName"
}
```
</details>

<details>
<summary>Constant expression field</summary>

```json
{
  "name": "country",
  "dataType": "String",
  "isNullable": false,
  "expression": "'USA'"
}
```
</details>

---

## Validation Rules

- `name`, `dataType`, and `expression` are required.  
- `expression` should evaluate to the declared `dataType`.  
- Inherits all validation rules from [Field](./Field.md).  

---

## Changelog

- **v1.0.0** — Added ExpressionField class doc
