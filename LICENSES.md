# EveryArrow licenses

This repository contains material under more than one license. The table below
defines the current source-release boundary. A directory-level `LICENSE` file
controls that directory when present; otherwise the repository-root `LICENSE`
controls first-party material.

| Path or material | License |
| --- | --- |
| First-party repository-root files, `.github/`, and `docs/` | Business Source License 1.1 (`BUSL-1.1`) |
| `event-manager/` | Business Source License 1.1 (`BUSL-1.1`), using the parameters in `event-manager/LICENSE` |
| `dittoe-engine/` | Business Source License 1.1 (`BUSL-1.1`), using the parameters in `dittoe-engine/LICENSE` |
| `installation-authorization/` | Elastic License 2.0 (`Elastic-2.0`), newly authored shared customer authorization client |
| `utilities/` | Apache License 2.0 |
| `dittoe-schema/` | Apache License 2.0 |
| `scripts/check_licenses.py`, `scripts/tests/` and newly authored license-check support | Elastic License 2.0 (`Elastic-2.0`) |
| `scripts/` | Elastic License 2.0 (`Elastic-2.0`) default for newly authored license checks; imported subdirectories below have separate rights checkpoints |
| `console/`, `plugins/`, `builds/`, `scripts/build/`, `scripts/docker/`, `scripts/test/`, `scripts/manual/`, `scripts/database-upgrades/`, `database/` | Imported source: no additional grant through relocation; directory rights checkpoints block distribution until #1 review |
| `docs/reference/` | Imported technical reference: relocation grants no additional rights; directory LICENSE checkpoint applies pending #1 review |
| `tools/Java/dittoe-runner/` | Original All Rights Reserved grant preserved in its local LICENSE; distribution review pending |
| Maven Wrapper files and other material carrying an upstream license notice | The license stated in that file or its accompanying notice |
| Third-party dependencies and separately packaged drivers | Their respective upstream licenses |
| `builds/everyarrow-installer/seed-data/adventureworks/` | Third-party sample package with preserved Microsoft and PostgreSQL-conversion MIT notices; exact upstream derivation remains under #35 review. Surrounding EveryArrow grants do not relicense the sample. |

`BSL 1.1` is the common abbreviation for the Business Source License 1.1.
`BUSL-1.1` is its SPDX identifier.

## Business Source License boundary

The Additional Use Grant is `None`. Before the Change Date, the Business Source
License permits non-production use, and all production use requires a separate
written commercial license from EveryArrow LLC.

Use the complete applicable `LICENSE` text when determining rights. This summary
does not replace or modify the license.

## Future commercial distributions

The approved direction in `docs/product-consolidation-plan.md` consolidates
eligible product code, Console and customer Docker tooling in this repository.
Issue #1 tracks adopting unmodified Elastic License 2.0 for eligible first-party
code while preserving Apache-2.0 and upstream boundaries. Existing core modules
have not transitioned: the table and LICENSE files describe the current grants.
Product authorization/credit protocols and private commercial terms are separate
from the source license text. Published releases keep their historical grants.

## ELv2 implementation checkpoint

The authoritative unmodified text is staged in
[`licenses/ELASTIC-LICENSE-2.0.txt`](licenses/ELASTIC-LICENSE-2.0.txt), with its
upstream revision and hash in [`licenses/README.md`](licenses/README.md).
Newly authored license-check tooling under `scripts/` uses that exact text. This does not
relicense existing modules. The existing entity grant and contributor rights
need completed paperwork before the core's approved ELv2 transition. See
[`docs/licensing-review.md`](docs/licensing-review.md) for evidence and blockers.

ELv2 does not define EveryArrow credit prices, mandatory reporting or
customer-specific execution entitlements. Those require separate reviewed
product/commercial documents. Current BSL and Apache rights remain effective;
product authorization plans do not alter historical grants.

The 2026-10-03 local consolidation adds customer source with unresolved rights.
Its directory LICENSE checkpoints explicitly prevent the root/scripts license
from silently relicensing imported code. This is preparation in an uncommitted
checkout, not permission to publish it or a completed ELv2 transition.

Packaged module licenses, notices and dependency inventory are discoverable at
`META-INF/everyarrow/<module>/`. Upstream terms are retained under the module's
`third-party/` tree, using Maven repository coordinates. The SBOM is an inventory,
not an opinion that dependency obligations or ownership have been resolved.
`licenses/historical/v0.6.0/` preserves the published release's license record.

## Embedded realtime libraries

The Event Manager distribution embeds `io.socket:engine.io-server` 6.3.2 and
`io.socket:socket.io-server` 4.1.2. Both are licensed under the Apache License
2.0. Event Manager overrides their transitive `org.json:json` dependency with
version 20250517, which is published as Public Domain.

## Separately packaged runtime driver

The DITTOE Engine MySQL connector uses MariaDB Connector/J, licensed under
LGPL-2.1-or-later. Maven copies the unmodified driver JAR to
`dittoe-engine/target/drivers/`; it is not embedded in the Business Source
License engine JAR. The engine manifest references that adjacent driver, which
may be replaced with a compatible version under its own license terms. The
distribution also places the corresponding source archive and license/source
notice beside the driver.
