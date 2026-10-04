---
sidebar_position: 8
title: ServerType
---

# ServerType

The **ServerType** enum represents the kinds of servers that a [Resource](./resource.md) can connect to.  
Each type describes the *category of system* hosting the data and dictates which connection details are required.

---

## Values

- `Stream`
- `API`
- `File`
- `Database`

---

## Relationships

- **Parent:** Server  
- **Children:** *(none)*  
- **Related Concepts:** [Resource](./resource.md), [Field](./Field.md)

---

## Notes

- `Database` → Relational or analytical databases (PostgreSQL, Snowflake, etc.).  
- `File` → Filesystems and object stores (local FS, S3, GCS, etc.).  
- `API` → REST/GraphQL endpoints and other HTTP-based services.  
- `Stream` → Streaming platforms (Kafka, Kinesis, Pulsar, etc.).  

---

## Changelog

- **v1.0.0** — Added complete ServerType enum
