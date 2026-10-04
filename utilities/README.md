# EveryArrow Utilities

> Part of the combined [EveryArrow repository](../README.md). This module
> contains reusable infrastructure and does not own product behavior.

Shared Java utility classes for EveryArrow modules and applications.

`JdbcConfigurationSnapshot.load(connection, schema, target)` is an opt-in JDBC
snapshot reader. The caller owns the connection, schema, transaction and lifecycle.
Its schema contract is `configuration_revision`, `configuration_definition` and
`configuration_value`; only editable, non-secret, non-null overrides are returned.
`installEnvironment()` applies those overrides to the shared environment cache at
startup. Ordinary environment loading does not invoke this reader or require a database.

This module is open source under the Apache License, Version 2.0. See
`LICENSE` for the full license text and `NOTICE` for attribution information.

## Public Release Safety

- Do not commit private environment files, generated `.bak` files, service
  keys, API keys, passwords, tokens, private keys, AWS account IDs, resource
  ARNs, or live endpoint configuration.
- Use tracked `.example` files as templates and keep local/private copies
  ignored.
- Plugin JARs are trusted code. Plugin directories must be writable only by
  trusted administrators or deployment automation.
- Optional cloud, database, OpenAI, and other external integrations
  must be exercised only through explicit local or CI jobs that are documented
  for that purpose.

## Release Hygiene

Release artifacts should be produced from protected release tags or branches,
with minimized CI permissions and documented artifact contents. AWS SDK
dependencies are optional and are not inherited by Event Manager or other
Utilities consumers; applications that deliberately use an AWS helper must add
the corresponding SDK modules themselves.

## AI Providers

`com.everyarrow.utilities.llm.openai.OpenAIClient` and
`com.everyarrow.utilities.llm.gemini.GeminiClient` both implement the
provider-neutral `AIClient` contract and consume `AIRequest`. Existing
`OpenAIProvider` and `OpenAIStructuredProvider` constructors remain compatible,
but also accept any `AIClient` for provider-neutral callers.

Select a provider per named workflow with `AIClientFactory.fromEnvironment`:

```text
EA_AI_JOB_RESPONSE_PROVIDER=GEMINI
EA_GEMINI_API_KEY=ENC[...]
```

The factory falls back to `EA_AI_PROVIDER`; supported values are `OPENAI` and
`GEMINI`. Provider keys are resolved through the standard encrypted
environment loader and must never be logged or checked in.

OpenAI returns the normalized
`choices` array used by existing callers. When the provider reports usage, the
same response object also contains a `usage` object with `prompt_tokens`,
`completion_tokens`, and `total_tokens`. Product code can therefore audit real
model consumption without parsing console output. Callers must tolerate a
missing `usage` object because provider responses are not guaranteed to include
it. Gemini retains its raw `usageMetadata` and exposes the same normalized
`usage` names. Gemini structured output uses `responseMimeType` and
`responseJsonSchema`; schemas are still validated by `StructuredAIResultParser`
before product code consumes them.

## Generated PostgreSQL failures

The insert, select-one and select-by-foreign-key procedure templates propagate
PostgreSQL exceptions instead of returning `status:error` JSON. The original
SQLSTATE, constraint information and cause remain available to JDBC and the
calling runtime's exception handling. Insert batch overflow raises invalid
parameter SQLSTATE `22023`; its 1,000-row limit and successful response remain
unchanged. Consumers that previously inspected error result bodies must use
their normal exception path for newly generated functions.

Updating this library does not rewrite installed database functions. Rebuild
the consuming generator and explicitly regenerate them before validating the
new behavior. Foundry's opt-in PostgreSQL test fixture covers these templates
together with its own generators; source-only template tests are not live
database evidence.

`TemplateSelectOne.getTemplate(List<String> primaryKeys)` additionally emits
object/non-null-key validation for consumers such as Foundry that supply their
complete key metadata. Missing key parts raise `22023`. The no-argument method
retains its existing template contract for other consumers. This overload does
not construct key predicates; the consumer must still provide the complete
`WHERE_CLAUSE` from that same metadata.

## Column nullability

The INSERT template and `InsertTemplateParameterGenerator` keep original JSON
rows alongside their typed records in one set-based statement. Defaults apply
only when a field is omitted. Explicit null is preserved and PostgreSQL decides
whether the column permits it. Consumers of `COLUMN_SELECT_VALUES` must use the
matching template's `supplied.value` and `x` aliases. Rebuild the consuming
generator and regenerate installed functions to activate the corrected SQL.

`MetadataUtils.ColumnMetadata.getNullable()` is true/false when JDBC
`IS_NULLABLE` or PostgreSQL `information_schema.is_nullable` establishes the
answer, and null when unknown. Existing constructors retain unknown metadata;
they do not assume a column is nullable or required. PostgreSQL enrichment
preserves JDBC nullability when its own value is unavailable.

`getRequiredInsertColumns()` returns known non-nullable, client-writable fields
without defaults. Consumers must keep required-field and explicit-null behavior
distinct, and database constraints remain authoritative. This metadata change
does not alter client tables or rewrite installed functions.

## License

EveryArrow Utilities is licensed under the Apache License, Version 2.0. You may
use, modify, and distribute this module under the terms of that license.

FoundryRefactor source update (not released): SelectProvider.generateSelectOne accepts an existing TableMetadata snapshot. Its SQL and complete-key predicates are rendered by the existing Utilities template and parameter generator. Column/key list order determines output; type-map iteration does not. The connection-backed single-select provider uses the same path and now validates all non-null key parts. Existing single-key substitution calls remain available. Tests are added but have not been executed; generated database functions change only after a build and explicit regeneration. See EveryArrow/everyarrow-private#40.

Select All, Count and Exists now consume TemplateFilteredRead through SelectProvider, with shared metadata-generated optional predicates. Removed the three Foundry-local dynamic SQL bodies and request-time information_schema lookups. Identifiers are quoted; scalar cast tokens are fixed by the supported type families. Existing request/response shapes remain, including Exists returning false without an effective filter and text comparison for other type families. These are not claims of complete action/type semantics. Added deterministic/predicate/quoting source regressions and opt-in PostgreSQL row/count and input-shape checks. No tests executed; no builds, commits or regeneration. Paging remains unfinished pending its contract.
Corrected the verified Utilities TemplateSelectByMany defect under everyarrow-private #40: replaced nested json_agg(json_agg(t)) with a single aggregate and removed catch-and-return SQLERRM handling. This template is consumed by SelectProvider's scalar FK mode. Its scalar argument and existing empty-result semantics are unchanged; this is not completion of composite FK metadata, GET binding or paging.

Added a template regression and an opt-in PostgreSQL fixture generating through SelectProvider and comparing scalar-FK rows with the corresponding generated count. Neither test has run. No builds, commits or live database changes. Full FK relationship/template consolidation remains unfinished. Existing worktree commit commands cover these files.

Deterministic metadata correction under everyarrow-private #40: MetadataUtils now orders primary-key columns by JDBC KEY_SEQ rather than returned row order. This feeds the existing template/schema consumers; no new metadata catalog. Incomplete/duplicate ordering and repeated key names fail explicitly rather than yielding a partial or arbitrary composite key. Keyless tables still return no primary key. Existing list mutability is preserved.

Added shuffled/invalid metadata regressions and an opt-in PostgreSQL fixture with PRIMARY KEY(z,a), whose declared ordering differs from alphabetical order. Tests remain unrun; source formatting checks only. No builds, commits or database changes. This does not settle paging names, keyless ordering, composite-FK naming or the other recorded product decisions. Worktree commit commands already include the changes.

SelectProvider.generateSelectPage renders numbered PostgreSQL pages with prefixed filter keys and same-statement totals, including empty/out-of-range pages. It is consumed by Foundry; generateSelectAll remains the existing unpaged API. The page template defaults to 50 rows and rejects sizes above 200; visible grid fill is a separate consumer concern. Count/Exists have explicit filter-prefix overloads for matching contracts. Live PostgreSQL fixture validation in Foundry passed 36 tests, including control/column name collisions.

SelectProvider has optional deleted-column overloads for generateSelectPage, generateCount, and generateExists. An explicitly supplied column must exist and be a NOT NULL boolean. The shared template predicates require that flag to be false, independently of caller-supplied filters. Existing overloads retain their unconfigured behavior. The caller owns validation of the complete lifecycle configuration, including the deletion-date column; these read overloads do not implement soft-delete mutations or child restrictions.

The same explicit deleted-column option is available on generateSelectOne. It combines the active-row predicate with the complete primary-key predicate, preserving single and composite-key validation. An excluded row has the same null result as another missing key.

SelectProvider also owns generateSelectByForeignKey and generateCountByForeignKey for the existing scalar-FK contract. Both accept the explicit deleted-column option and render quoted identifiers through shared templates. These methods consume an actual metadata-selected FK column; they do not discover or infer relationships, and do not establish composite-FK semantics.

The PostgreSQL UpdateProvider.generatePatch(metadata, tableName) entry point generates complete-key PATCH SQL through the shared template. It preserves omitted values, respects explicit nulls and database constraints, rejects unsupported fields, caps requests at ten records, and propagates SQL failures. The two-argument entry point has no deletion policy; policy-aware callers use the explicit overload described below. Existing legacy constructor behavior is unchanged.

The explicit generatePatch(metadata, tableName, deletedColumn, deletedAtColumn) overload now protects lifecycle columns, locks matched targets in primary-key order, and rejects a request containing a deleted target before updating any rows. Both marker columns must have valid writable metadata. Foundry validates saved policy and removes lifecycle fields from the generated PATCH schema. Other write actions still require their own policy integration; this is not a complete soft-delete lifecycle.

InsertProvider.generateActiveInsert(metadata, tableName, deletedColumn, deletedAtColumn) uses the existing insert template to create active lifecycle state (false flag, NULL deletion date) independently of table defaults. It rejects caller-supplied lifecycle fields and leaves other omission/default/null handling intact. Foundry excludes those fields from insert input and required-field schemas. It does not add or alter client columns.

UpsertProvider.generate(metadata, tableName) generates a set-based PostgreSQL MERGE (PostgreSQL 15+) through the shared upsert template. New rows apply metadata defaults only for omitted inputs; existing rows preserve omitted fields. Complete keys, explicit null/constraints, unsupported fields and the 1000-record maximum are enforced. Database-owned conflict keys remain unsupported. Concurrent insertion of the same previously absent key can raise a database conflict rather than automatically retrying. Policy-aware overloads are described below.

Policy-aware UpsertProvider.generate accepts explicit deletion columns, sets false/NULL for new rows, protects lifecycle input fields and raises if a deleted match prevents all requested rows from being affected. The request rolls back on that error. Insert, PATCH and upsert share SoftDeletePolicy metadata validation, also consumed by Foundry configuration. Concurrent-writer and PostgreSQL-version checks remain separate validation requirements.

UpdateListProvider.generate(metadata, tableName, policy) generates bounded complete-key set updates. The ids array accepts scalars for a single-column key and objects for composite keys; unmatchedKeys always contains complete objects. Typed duplicates and empty lists fail. With a validated SoftDeletePolicy, deleted targets are unmatched and lifecycle changes are rejected. Matching-row constraint errors propagate and roll back the request. PostgreSQL MATERIALIZED CTE support is required.

MetadataUtils.getChildReferences reads exported JDBC foreign keys as immutable constraint records with ordered parent/child column pairs. It preserves unique-key targets and rejects missing names, invalid/duplicate/gapped KEY_SEQ values rather than flattening a relationship into unrelated columns. Catalog/schema/table identities remain explicit. This is the metadata input for child-reference restrictions; it does not itself enforce Soft Delete.

SoftDeleteProvider generates an explicit flag/date update using validated policy and complete child-reference metadata. It locks the matched parent, rejects active references (all child rows when no child policy is supplied), preserves the physical row, and leaves an existing deletion timestamp unchanged on repeat calls. Missing/already-deleted targets return affectedCount zero. It does not enforce active-parent constraints against arbitrary external writers, add triggers, cascade, or restore.

SelectManyProvider generates bounded complete-key reads from table metadata, with optional SoftDeletePolicy. Single-column keys use scalar ids; composite keys use complete objects. The response contains rows, requestedCount, matchedCount and unmatchedKeys in request order. Empty arrays return empty results; duplicate typed keys and incomplete keys fail. This replaces the Foundry-local first-key-only SQL; consumers must use the response object rather than the former bare array. HTTP size constraints still apply independently of the 10,000-key database limit.

MetadataUtils.getParentReferences reads imported JDBC keys into the same immutable ForeignKeyReference model as getChildReferences. Both directions share validation and preserve composite column pairing and unique-key targets. Parent-reference discovery alone does not reject writes to deleted parents; that generator integration remains incomplete.
InsertProvider.generateWithParents consumes explicit parent policies and checks actual inserted values through the shared ParentReference template. Referenced parent rows are locked FOR SHARE and deleted parents raise SQLSTATE 23503, rolling back the function call. PATCH, UpdateList, and upsert use the same parent policy; concurrency validation remains outstanding.
UpdateProvider.generatePatchWithParents validates stored references from UPDATE RETURNING through the same parent-policy template used by inserts. It retains field omission and complete-key behavior. UpdateList and upsert also consume parent policies.
UpdateListProvider now also accepts explicit parent policies. The template retains unmatched-key reporting and validates only updated rows through the shared parent check. Concurrent execution remains outstanding.

UpsertProvider accepts explicit parent policies and validates the stored rows matching the complete request keys after MERGE. Defaults are not evaluated again. Deleted references raise SQLSTATE 23503. This assumes generated operations do not have external triggers rewriting primary keys; arbitrary client triggers and concurrent execution require separate validation.

SelectProvider JSON foreign-key read/count overloads accept an ordered list of relationship columns. Every component is required and typed from JDBC metadata; missing/null components raise SQLSTATE 22023. The shared template applies the configured active-row predicate. Single-column overloads retain their function names and delegate to the same implementation.

JSON foreign-key list reads return [] when no active rows match, including deleted-only matches. The paired count remains an object with count zero.
