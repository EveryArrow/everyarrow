---
sidebar_position: 3
title: PipelineMetadata
---

# PipelineMetadata

The **PipelineMetadata** class is the main structure and represents a **DITTOE Schema**.  
It provides the complete definition of a pipeline, including **source and target resources** and their **field-level mappings**.

The purpose of this schema is to allow a single structure to define any data integration routine, whether in an **external tool** (e.g., NiFi, SSIS, Airflow, Informatica, Talend, Spark, AWS Glue, Azure Data Factory) or in a **custom software implementation**.  

Within custom systems, it defines distinct sets of behaviors specific to a pipeline.  
Within external engines, it can be injected to set external parameters.  

The schema can be serialized to JSON Schema or YAML, stored externally, and later retrieved/deserialized in response to **signals** such as FileWatchers, Schedulers, Webhooks, or Queues.

---

## JSON Shape (Canonical)

```json
{
  "id": "uuid",
  "shortName": "string",
  "description": "string",
  "createDate": "YYYY-MM-DD",
  "createdBy": "string",
  "lastUpdatedBy": "string",
  "lastUpdatedDate": "YYYY-MM-DD",
  "globalProperties": { "key": "value" },
  "behaviors": [ /* Behavior[] */ ],

  "sourceResourceToProcess": { /* Resource */ },
  "targetResourceToProcess": { /* Resource */ },
  "S2TMap": [ /* SourceToTargetMapping[] */ ]
}
```

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `id` | string(UUID) | ✓ | Unique identifier for this pipeline metadata. *(inherited)* |
| `shortName` | string | ✓ | Short name for the schema. *(inherited)* |
| `description` | string |  | Description of the schema. *(inherited)* |
| `createDate` | date | ✓ | Date the pipeline metadata was created. *(inherited)* |
| `createdBy` | string | ✓ | Actor who created the metadata. *(inherited)* |
| `lastUpdatedBy` | string |  | Actor who last updated the metadata. *(inherited)* |
| `lastUpdatedDate` | date |  | Date the metadata was last updated. *(inherited)* |
| `globalProperties` | object(map[string,string]) |  | Arbitrary key-value properties passed at runtime to external systems. *(inherited)* |
| `behaviors[]` | array([Behavior](./behavior.md)) |  | List of pipeline behaviors. *(inherited)* |
| `sourceResourceToProcess` | [Resource](./resource.md) | ✓ | The source resource for the pipeline (File, API, Database, or Stream). |
| `targetResourceToProcess` | [Resource](./resource.md) | ✓ | The target resource for the pipeline (File, API, Database, or Stream). |
| `S2TMap[]` | array([SourceToTargetMapping](./SourceToTargetMapping.md)) |  | Field-level mappings from source to target, including transformations. |

---

## Relationships

- **Parent:** *(none)*  
- **Children:** [Resource](./resource.md), [SourceToTargetMapping](./SourceToTargetMapping.md), [Behavior](./behavior.md)  
- **Related Concepts:** DEAL transformation language, external ETL/integration engines (NiFi, SSIS, Airflow, etc.)

---

## Examples

<details>
<summary>Database to File pipeline</summary>

```json
{
  "id": "123e4567-e89b-12d3-a456-426614174000",
  "shortName": "CustomerExport",
  "description": "Exports customer data from PostgreSQL to CSV",
  "createDate": "2025-01-01",
  "createdBy": "data.eng",
  "globalProperties": { "batchSize": "5000" },
  "sourceResourceToProcess": {
    "resourceID": 101,
    "resourceName": "postgres.public.customers",
    "server": { "id": 1, "name": "CustomerDB", "type": "Database" }
  },
  "targetResourceToProcess": {
    "resourceID": 202,
    "resourceName": "s3://bucket/customers.csv",
    "server": { "id": 3, "name": "FileDrop", "type": "File" }
  },
  "S2TMap": [
    { "sourceField": { "name": "id", "dataType": "UUID" }, "targetField": { "name": "id", "dataType": "UUID" } },
    { "sourceField": { "name": "email", "dataType": "String" }, "targetField": { "name": "email", "dataType": "String" } }
  ]
}
```
</details>

<details>
<summary>API to Database pipeline</summary>

```json
{
  "id": "789e0123-e89b-12d3-a456-426614174999",
  "shortName": "OrdersSync",
  "description": "Syncs orders from REST API to MySQL database",
  "createDate": "2025-02-15",
  "createdBy": "integration.bot",
  "sourceResourceToProcess": {
    "resourceID": 501,
    "resourceName": "https://api.example.com/orders",
    "server": { "id": 10, "name": "OrdersAPI", "type": "API" }
  },
  "targetResourceToProcess": {
    "resourceID": 601,
    "resourceName": "mysql.orders",
    "server": { "id": 20, "name": "OrdersDB", "type": "Database" }
  },
  "S2TMap": [
    { "sourceField": { "name": "orderId", "dataType": "String" }, "targetField": { "name": "id", "dataType": "UUID" } },
    { "sourceField": { "name": "createdAt", "dataType": "DateTime" }, "targetField": { "name": "order_date", "dataType": "Date" } }
  ]
}
```
</details>

---

## Validation Rules

- `id`, `shortName`, `sourceResourceToProcess`, and `targetResourceToProcess` are required.  
- `S2TMap` entries must reference valid source and target fields.  
- Field-level mappings must be type-compatible or explicitly transformed.  
- Behaviors should be valid [BehaviorType](./BehaviorType.md) instances.  

---

## Changelog

- **v1.0.0** — Added PipelineMetadata class doc  
