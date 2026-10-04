---
sidebar_position: 9
title: StageType
---

# StageType

The **StageType** enum defines the six **BAPPTE** stages that a pipeline passes through:

- **Begin** — Initial setup and validation before acquisition.  
- **Acquire** — Ingest data from the source system.  
- **Process** — Transform, validate, enrich, or filter the acquired data.  
- **Package** — Prepare data for delivery (e.g., batch, micro‑batch, compress, mask).  
- **Transmit** — Deliver data to the target system.  
- **End** — Finalize execution, archive, logging, and clean‑up.  

These stages provide a **structured lifecycle** for data pipelines, ensuring that all transformations and operations are anchored to a predictable flow.

---

## Enum Values

```json
[
  "Begin",
  "Acquire",
  "Process",
  "Package",
  "Transmit",
  "End"
]
```

---

## Relationships

- **Used in:** [StagedBehavior](./StagedBehavior.md)  
- **Parent Concepts:** BAPPTE lifecycle in the [PipelineMetadata](./PipelineMetadata.md) model.

---

## Examples

<details>
<summary>Acquire stage example</summary>

```json
{
  "name": "FetchOrders",
  "behaviorType": "SourceRetrieval",
  "stageType": "Acquire",
  "order": 10
}
```
</details>

<details>
<summary>Package stage example</summary>

```json
{
  "name": "CompressOutput",
  "behaviorType": "Compression",
  "stageType": "Package",
  "order": 5
}
```
</details>

---

## Changelog

- **v1.0.0** — Added StageType enum doc
