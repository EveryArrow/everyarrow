# AdventureWorks PostgreSQL sample package

This is the existing deterministic EveryArrow sample fixture, relocated without
changing the compressed SQL or manifest. It is sample data, not an export of
EveryArrow's customer, marketing, billing or licensing database.

## Verified local provenance

- Donor: `EveryArrow/ea-internals`, commit
  `ff5968c2f47b1de4f39049f56fe07eceee5d30a6`, original path
  `builds/everyarrow-installer/seed-data/adventureworks/`.
- Compressed SQL: 20,051,197 bytes, SHA-256
  `593c4a3b099f15abf57f52bc0cb4e43c7ea120c07ecaed45bab1c6b6ea0234ec`.
- Uncompressed SQL: 106,828,915 bytes, SHA-256
  `474761db69861fc6642f15f1ca5f1a8753983059ba3b7acb3238cc54dad419ee`.
- PostgreSQL 16 dump; 68 base tables in `humanresources`, `person`, `production`,
  `purchasing` and `sales`. The manifest declares 759,240 rows. Static relocation
  checks verified hashes, sizes, table identities and manifest totals; no SQL
  was executed and actual restored row counts remain runtime validation.

## Upstream notices and remaining evidence

Microsoft publishes AdventureWorks under its SQL Server samples repository:
https://github.com/microsoft/sql-server-samples/tree/master/samples/databases/adventure-works
Its MIT notice is preserved in `LICENSE-MICROSOFT.txt`, retrieved from
https://raw.githubusercontent.com/microsoft/sql-server-samples/master/license.txt
on 2026-10-04.

The PostgreSQL conversion project is
https://github.com/lorint/AdventureWorks-for-Postgres . Its MIT notice is preserved
in `LICENSE-POSTGRES-CONVERSION.txt`, retrieved from
https://raw.githubusercontent.com/lorint/AdventureWorks-for-Postgres/master/LICENSE
on 2026-10-04. Retaining this notice is conservative attribution, not proof that
this particular dump was generated with that project's scripts.

The donor manifest does not record the exact upstream download, revision or
conversion recipe. Those derivation details remain unresolved under
https://github.com/EveryArrow/everyarrow/issues/35 before public distribution.
Relocation makes the existing local build input available; it does not certify
release provenance or change the license of surrounding EveryArrow code.

Both existing package-copy paths preserve this README and the two notices
alongside the sample seed. Keep their bytes and the manifest checksum checks
intact when packaging or replacing the dataset.
