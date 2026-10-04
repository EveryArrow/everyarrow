---
sidebar_position: 6
title: Server
---

# Server

A **Server** represents any external system that a Resource connects to. This could be a **database**, an **API host**, a **file storage** location, or a **streaming platform**. The Server abstracts the connectivity details—hostnames, ports, credentials, protocols—into a standardized, declarative object so pipelines remain generic and reusable.

---

## JSON Shape (Canonical)

```json
{
  "type": "Database | API | File | Stream",
  "connectionDetails": {
    "host": "string",
    "port": "string",
    "user": "string",
    "password": "REDACTED",
    "database": "string",
    "schema": "string",
    "basePath": "string",
    "baseUrl": "string",
    "token": "REDACTED",
    "topic": "string"
  },
  "resource": { /* optional back-reference: Resource */ },
  "additionalProperties": { /* per-server extra settings */ },
  "security": { "classification": "internal | restricted | public", "tags": [] }
}
```

> **Notes**
> - Keys under `connectionDetails` vary by `type` (see Field Reference).
> - Secrets must **never** be stored in public docs; use `REDACTED` placeholders.
> - `resource` is optional and typically set from the Resource side to avoid cycles.

---

## Field Reference

| Path | Type | Req | Description |
|---|---|:--:|---|
| `type` | enum | ✓ | One of `Database`, `API`, `File`, `Stream`. |
| `connectionDetails` | object | ✓ | Transport/connection parameters; required keys depend on `type`. |
| `connectionDetails.host` | string |  | Hostname/IP or API base host (Database/API/Stream). |
| `connectionDetails.port` | string |  | Port as string (Database/Stream). |
| `connectionDetails.user` | string |  | Username or client id. |
| `connectionDetails.password` | string |  | Password/secret — **never** shown in cleartext in docs. |
| `connectionDetails.database` | string |  | Database/catalog name (Database). |
| `connectionDetails.schema` | string |  | Default schema/namespace (Database). |
| `connectionDetails.basePath` | string |  | Filesystem or object-storage base path (File). |
| `connectionDetails.baseUrl` | string |  | API base URL (API). |
| `connectionDetails.token` | string |  | Bearer/API token — redacted in examples. |
| `connectionDetails.topic` | string |  | Stream topic/channel (Stream). |
| `resource` | object(Resource) |  | Optional back-reference to owning Resource. |
| `additionalProperties` | object |  | Extra driver-specific settings (timeouts, SSL flags, etc.). |
| `security` | object |  | Classification and governance tags for this server. |

### Required keys by `type`

| `type` | Required `connectionDetails` keys | Notes |
|---|---|---|
| `Database` | `host`, `port`, `user`, `password`, `database` | Optionally `schema`. SSL keys may be required in secure environments. |
| `API` | `baseUrl` | Auth via `token` or `user`+`password`/client secret. |
| `File` | `basePath` | For S3/Cloud, use a URL-style path (e.g., `s3://bucket/prefix`). |
| `Stream` | `host`, `port`, `topic` | Additional stream configs in `additionalProperties` (e.g., `streamType`). |

---

## Relationships

- **Parent:** Resource (a Resource owns a Server)
- **Children:** *(none)*
- **Related Concepts:** [Resource](./resource.md)

---

## Examples

<details>
<summary>PostgreSQL Server (Database)</summary>

```json
{
  "type": "Database",
  "connectionDetails": {
    "host": "db.example.com",
    "port": "5432",
    "user": "etl_user",
    "password": "REDACTED",
    "database": "sales",
    "schema": "public"
  },
  "additionalProperties": { "ssl": "require", "connectTimeoutSec": "30" },
  "security": { "classification": "internal", "tags": ["pii:false"] }
}
```
</details>

<details>
<summary>Filesystem / S3 Server (File)</summary>

```json
{
  "type": "File",
  "connectionDetails": {
    "basePath": "s3://data-landing/customers/"
  },
  "additionalProperties": { "region": "us-east-1" },
  "security": { "classification": "public", "tags": [] }
}
```
</details>

<details>
<summary>API Server</summary>

```json
{
  "type": "API",
  "connectionDetails": {
    "baseUrl": "https://api.vendor.com/v1",
    "token": "REDACTED"
  },
  "additionalProperties": { "timeoutMs": "10000" },
  "security": { "classification": "restricted", "tags": ["scope:read"] }
}
```
</details>

<details>
<summary>Streaming Server</summary>

```json
{
  "type": "Stream",
  "connectionDetails": {
    "host": "kafka.example.com",
    "port": "9092",
    "topic": "events.customer"
  },
  "additionalProperties": { "streamType": "Kafka" },
  "security": { "classification": "internal", "tags": [] }
}
```
</details>

---

## Validation Rules

- `type` must be one of: `Database`, `API`, `File`, `Stream`.
- Enforce required `connectionDetails` keys per `type` (matrix above).
- Reject if any secret appears unredacted in documentation artifacts.
- Warn on unknown `additionalProperties` keys unless explicitly whitelisted.
- If `resource` is present, its `server` must be **this** object (no mismatched links).

---

## Changelog

- **v1.0.0** — Initial schema
