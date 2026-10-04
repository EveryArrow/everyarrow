---
sidebar_position: 7
title: BehaviorType
---

# BehaviorType

The **BehaviorType** enum represents the types of behaviors available in the Pipeline Metadata model.  
Each type corresponds to an activity/task that can be performed during the execution of a pipeline.

---

## Values

- `Formatting`
- `SourceRetrieval`
- `TargetInsertUpdate`
- `Transformation`
- `Encryption`
- `Logging`
- `Instrumentation`
- `lineageTracking`
- `KeyGeneration`
- `Masking`
- `Deduplication`
- `SchemaEvolution`
- `Retry`
- `SchemaValidation`
- `DQRuleChecks`
- `Archive`
- `MicroBatch`
- `DataScienceAlgorithms`
- `CustomCode`
- `Compression`
- `ExternalWidget`
- `Cache`

---

## Relationships

- **Parent:** Behavior  
- **Children:** *(none)*  
- **Related Concepts:** [Pipeline Metadata](./PipelineMetadata.md), [Stage](./StageType.md)

---

## Notes

- Behaviors are declaratively attached to pipeline stages (BAPPTE) and define *how* a pipeline executes tasks.  
- Multiple behaviors can be chained together in the same stage.  
- Certain types (e.g., `SchemaValidation`, `DQRuleChecks`) enforce governance rules.  
- Others (e.g., `Formatting`, `Masking`) transform or secure data before transmission.

---

## Changelog

- **v1.0.0** — Added complete BehaviorType enum
