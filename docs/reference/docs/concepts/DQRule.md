---
sidebar_position: 12
title: DQRule
---

# DQRule

The **DQRule** class represents a **Data Quality Rule**.  
Pipelines can use rules to assert whether data is valid before it is inserted into the target resource.  
Although not yet fully implemented, the design anticipates using the **DEAL** transformation language for rule assertions.

---

## JSON Shape (Canonical)

```json
{
  "ruleName": "string",
  "ruleExpression": "string"
}
```

---

## Field Reference

| Field | Type | Req | Description |
|---|---|:--:|---|
| `ruleName` | string | ✓ | Name of the data quality rule. |
| `ruleExpression` | string | ✓ | Expression of the rule, expected to be written in DEAL (Data Expression Assertion Language). |

---

## Relationships

- **Parent:** Pipeline Metadata  
- **Children:** *(none)*  
- **Related Concepts:** [Behavior](./behavior.md), [Source-to-Target Mapping](./SourceToTargetMapping.md)

---

## Examples

<details>
<summary>Simple non-null check</summary>

```json
{
  "ruleName": "NotNullEmail",
  "ruleExpression": "email IS NOT NULL"
}
```
</details>

<details>
<summary>Domain whitelist using DEAL</summary>

```json
{
  "ruleName": "ValidEmailDomain",
  "ruleExpression": "endsWith(email, '@example.com')"
}
```
</details>

---

## Validation Rules

- `ruleName` and `ruleExpression` are required.  
- Rules should be written in the DEAL language once implemented.  
- Expressions must evaluate to a boolean (true = pass, false = fail).  
- Pipelines should only insert data into the target if **all rules pass**.  

---

## Changelog

- **v1.0.0** — Initial DQRule class doc
