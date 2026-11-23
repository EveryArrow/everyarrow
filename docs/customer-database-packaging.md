# Customer database inputs

The maintained customer bootstrap is `builds/everyarrow-installer/seed-sql/`.
The upgrade order is `scripts/database-upgrades/everyarrow-docker-manifest.json`.
Both paths consume the three canonical `database/finance/` contracts directly:
ledger, status/summary functions, then activation import. The installer copies
these bytes after the 22 platform seeds; it fails before copying if any required
SQL input is absent. Credits use the existing runtime `DB_NAME` connection,
with `finance` as the schema. There is no separate development finance database.
The database stage fingerprints the migration manifest/directory, manual inputs,
platform seeds, finance source and their packaging helpers from committed Git
trees. A change to any of these invalidates database-stage reuse.

During consolidation, 63 customer migrations retained their original IDs,
transaction modes and bytes. `database/migration-provenance.json` records those
immutable checksums and two exclusions. Four `\ir` dependencies have their own
manifest entries and checksums. The flat packager rejects includes that are
missing, external or resolve to a different source directory. Finance is added
through three new forward migration IDs; existing migration hashes are unchanged.

The fresh DDL omits three obsolete backup tables. Fresh data omits 64 marketing
table registrations, 15 marketing capabilities and three private application
capabilities. Connector types, the product Console, role templates and product
registrations remain. SQL snippets stored as Console code templates are product
examples, not inserted customer records. No reflected database directory is
required by customer packaging. The Perch packaging test reads the selected
plugin's actual service metadata and checks its required function signatures.

The cloud demo-account migration and private job-worker migration are excluded.
Existing installations may still have their old ledger entries, connections and
permissions: package selection does not delete these. Any retirement must be
reviewed against the live installation and delivered as a forward migration;
do not overwrite history or drop customer-owned records.

Perch execution queries use `instrument_unit.id` as the unit key. Monitoring
statistics scope both the unit and execution rows to the requested customer,
allowing project queries to use the existing
`instrument_execution_project_start_idx` index on `(customer_id, project_id,
start_time)`. Migration `20261122_perch_execution_stats_issue_46` adds the key
and updates existing installations without adding a redundant project-only
index. Its shared fresh-install and upgrade input is
`builds/everyarrow-installer/seed-sql/76_perch_execution_stats_issue_46.sql`.

## Remaining release evidence

Finance SQL has not been applied. Fresh-install/upgrade parity and least-privilege
finance access are not proved by file checks. In particular, finance service functions
are not yet included in the runtime grant policy; do not enable credit gating
and assume the configured runtime role can execute them. The finance schema,
function hardening and trusted activation-import privileges need review under
#35 with #32/#33's runtime contracts. Historical role-list labels and configuration
source descriptions still mention old internal applications; trace their
metadata/generator owner before correcting generated SQL.

The existing AdventureWorks seed and unchanged manifest now live in
`builds/everyarrow-installer/seed-data/adventureworks/`. Their README records the
donor commit, verified compressed/uncompressed checksums, sample-table inventory
and upstream MIT notices. Both package-copy paths preserve the notices and fail
before copying when required notice files are absent. Exact upstream revision
and conversion provenance remain unresolved under #35 before public distribution.
The relocation supplies the existing local build input; it does not establish
release readiness. No sample SQL was executed during relocation.

Imported source grants remain unresolved under #1. These changes are local and
uncommitted. Andy-run Java compilation, PostgreSQL fresh/upgrade tests, Docker
images/layers and rollback/readiness verification remain required before release.

Static checks that do not build or apply SQL:

```powershell
node --test builds/everyarrow-installer/test/customer-database-package.test.mjs
powershell -File scripts/test/customer-database-package.issue-35.tests.ps1
```

The installer package's default `test` script runs source and packaging tests.
The missing AdventureWorks package has been supplied; Andy must rerun the suite
to establish its current result. The separate `test:database` command runs
`test/security-runtime-boundary.integration.mjs` against an isolated PGlite
database, requires `EA_PGLITE_MODULE`, and executes SQL. It has not been run in
this work; it remains required integration evidence, alongside real PostgreSQL.
