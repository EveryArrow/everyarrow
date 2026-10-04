# EveryArrow deployment-generation source

This is existing deployment-generation source in the canonical `EveryArrow/everyarrow`
product repository. It generates Docker deployment files, runtime configuration
and durable identity-volume mounts, and consumes the product's release assets.
It does not contain EA's purchasing, signing or private authority services.

The approved customer distribution is Docker/Compose setup and runtime without
a required host setup CLI or language toolchain. This implementation currently
requires host Node and invokes host Maven by default, so it does not yet meet
that contract. Reuse its database, network, configuration and identity contracts
in the existing Docker release flow; do not treat this CLI as a customer prerequisite.

See
[the product guide](../../docs/product-guide.md),
[database packaging](../../docs/customer-database-packaging.md) and
[installation authorization](../../docs/installation-authorization.md).
Current distribution prerequisites are incomplete; this source is not a
published, verified installer release. The package's default tests inspect
source and packaging; `test:database` separately executes isolated SQL integration.
