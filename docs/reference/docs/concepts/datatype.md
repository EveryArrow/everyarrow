---
sidebar_position: 9
title: DataType
---

# DataType

The **DataType** enum defines the possible types of data that a [Field](./Field.md) can hold.  
It provides a canonical vocabulary across Resources and Pipelines so that mappings and validations can be performed consistently.

---

## Values

- `String`
- `Integer`
- `Double`
- `Decimal`
- `Boolean`
- `Date`
- `DateTime`
- `Time`
- `UUID`
- `TimeWithTimeZone`
- `DateTimeWithTimeZone`
- `JSON`
- `JSONB`
- `Array`
- `Number`
- `Bytes`

---

## Relationships

- **Parent:** Field  
- **Children:** *(none)*  
- **Related Concepts:** [Resource](./resource.md), [Source-to-Target Mapping](./SourceToTargetMapping.md)

---

## Notes

- `String` → Variable-length text values.  
- `Integer` → Whole numbers.  
- `Double` → Floating-point with double precision.  
- `Decimal` → Fixed precision/scale numbers for financial data.  
- `Boolean` → True/False.  
- `Date` → Calendar date (no time).  
- `DateTime` → Timestamp without timezone.  
- `Time` → Time of day without timezone.  
- `UUID` → Universally unique identifier.  
- `TimeWithTimeZone` → Time of day with offset.  
- `DateTimeWithTimeZone` → Full timestamp with offset.  
- `JSON` / `JSONB` → JSON structures (plain vs. binary optimized).  
- `Array` → Ordered collection of values of the same type.  
- `Number` → Generic numeric type (catch-all).  
- `Bytes` → Binary large objects.  

---

## Changelog

- **v1.0.0** — Added complete DataType enum
