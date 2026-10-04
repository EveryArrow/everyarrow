---
title: Import connections
sidebar_position: 1
---

# Import connections

Use a connection file to add several connections to the current project at once.

## Import a file

1. Open **Connections**.
2. Select **Import**.
3. Choose a JSON connection file.
4. Select **Import**.

EveryArrow checks the entire file before making changes. If any connection is invalid, nothing is imported and the dialog lists the problems to fix.

## File format

The file must use schema version `1` and contain one or more connections:

```json
{
  "schemaVersion": 1,
  "connections": [
    {
      "name": "Local PostgreSQL",
      "serverType": "PostgreSQL",
      "connectionDetails": {
        "host": "127.0.0.1",
        "port": 5433,
        "database": "marketing",
        "user": { "$env": "EA_CONNECTION_MARKETING_POSTGRES_USER" },
        "password": { "$env": "EA_CONNECTION_MARKETING_POSTGRES_PASSWORD" }
      }
    }
  ]
}
```

Connection names must be unique within the file. `serverType` must match a connection type available in EveryArrow. The fields in `connectionDetails` depend on that connection type.

## Credentials

Use an environment reference for passwords, access keys, service-account keys, and other protected values:

```json
{ "$env": "ENVIRONMENT_VARIABLE_NAME" }
```

The environment variable must be available to Event Manager when you import the file. Do not put credentials directly in the JSON file.

## Existing connections

EveryArrow matches existing connections by name for the current customer:

- A matching connection with the same type is updated when its settings differ.
- An unchanged connection is added to the current project if needed.
- A matching name with a different connection type is rejected.

The import is all-or-nothing: EveryArrow does not leave partially imported connections behind.
