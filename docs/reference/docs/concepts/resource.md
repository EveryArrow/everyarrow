---
sidebar_position: 6
title: Resource
---

# Resource

The **Resource** class represents the **source or target** of data.  
A Resource is bound to a [Server](./server.md) and can be one of: **API, File, Stream, Database**.  
It defines a logical dataset (table, file, endpoint, stream topic) along with its per‑resource properties and schema fields.

---

## JSON Shape (Canonical)

```json
{
  "resourceID": 0,
  "resourceName": "string",
  "server": { /* Server */ },
  "strategy": "string",
  "resourceProperties": { "key": "value" },
  "fields": [ /* Field[] */ ]
}
```

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `resourceID` | integer | ✓ | Unique identifier for the resource. |
| `resourceName` | string | ✓ | Human‑readable name of the resource. |
| `server` | [Server](./server.md) | ✓ | The server where this resource resides. |
| `strategy` | string |  | Read/write strategy specific to this resource (validated at server instantiation). |
| `resourceProperties` | object(map[string,string]) |  | Per‑resource settings (e.g., file format, delimiter, schema/table, path). |
| `fields[]` | array([Field](./Field.md)) |  | Schema fields describing the structure of the resource. |

---

## Relationships

- **Parent:** [Server](./server.md) (a server hosts one or more resources)  
- **Children:** [Field](./Field.md)  
- **Related Concepts:** [ServerType](./ServerType.md), [PipelineMetadata](./PipelineMetadata.md)

---

## Examples

<details>
<summary>Database table</summary>

```json
{
  "resourceID": 101,
  "resourceName": "postgres.public.customers",
  "server": {
    "id": 1,
    "name": "CustomerDB",
    "type": "Database",
    "connectionDetails": {
      "host": "db.example.com",
      "port": "5432",
      "databaseType": "postgresql",
      "databaseName": "customers"
    }
  },
  "strategy": "read",
  "resourceProperties": { "schema": "public", "table": "customers" },
  "fields": [
    { "name": "id", "dataType": "UUID", "isNullable": false },
    { "name": "email", "dataType": "String", "isNullable": false }
  ]
}
```
</details>

<details>
<summary>File object</summary>

```json
{
  "resourceID": 202,
  "resourceName": "s3://bucket/customers/exports/*.csv",
  "server": {
    "id": 3,
    "name": "FileDrop",
    "type": "File",
    "connectionDetails": { "filePath": "/data/input", "fileFormat": "csv" }
  },
  "strategy": "write",
  "resourceProperties": { "delimiter": ",", "header": "true" },
  "fields": [
    { "name": "id", "dataType": "UUID", "isNullable": false },
    { "name": "email", "dataType": "String", "isNullable": false }
  ]
}
```
</details>

---

## Validation Rules

- `resourceID`, `resourceName`, and `server` are required.  
- `strategy` value will be validated against the server’s supported strategies during server instantiation.  
- `resourceProperties` should align with the `server.type` (e.g., `fileFormat` for File, `schema/table` for Database).  
- `fields` (if provided) should be consistent with mappings and downstream targets.  

---

## Changelog

- **v1.0.0** — Added Resource class doc
