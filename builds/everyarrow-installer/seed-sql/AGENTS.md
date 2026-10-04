# Fresh-install database inputs

These reviewed seed inputs are the maintained fresh-install product contract.
They originated from the existing installer, not a new database reflection path.
The first DDL/data files are curated to remove obsolete backup objects and
private marketing registrations. Never reintroduce real principals, customers,
credentials, connection fixtures or internal systems through an export.

Files also referenced by the upgrade manifest are immutable historical inputs.
Preserve their bytes and IDs. Use forward migrations for behavioral corrections.
Credit SQL is canonical in `../../../database/finance/`; the installer copies
those same files after the product seeds. Runtime finance privilege review,
fresh-install/upgrade SQL execution and sample-data rights remain release gates.
