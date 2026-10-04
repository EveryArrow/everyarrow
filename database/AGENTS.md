# Customer database contracts

`finance/` is the canonical customer-local credit SQL source after consolidation.
Keep private account, payment, issuer/signing and authority persistence outside
the product. Use the same reviewed contracts for fresh-install and upgrade
packaging; preserve applied migration IDs and hashes. Do not hand-edit reflected
database exports or apply SQL without explicit environment authorization.

Schema permissions and activation-import validation remain backend boundaries.
The current imported finance contracts retain their existing behavior; the wallet,
units, offline allowance, settlement and privilege review is still open. Product
docs live under `../docs/`.
