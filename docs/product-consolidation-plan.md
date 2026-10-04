# Canonical product consolidation

## Current implementation checkpoint, 2026-10-03

Customer distribution correction: setup and runtime belong in Docker and Docker
Compose. Customers must not need host Node, Java, Maven, npm or a mandatory setup
CLI. Product images contain the Console, Event Manager with selected plugins,
Runner and supporting services; required bootstrap tasks run in containers.
Customer data and machine identity persist outside image layers. The existing
host `create-everyarrow` path invokes Maven by default and does not yet satisfy
this requirement. Its runtime/database/identity contracts remain inputs to the
existing staged Docker flow; it is not the required customer installation path.
Build-engineering tools may remain in this repository. Private EA payment,
signing and authorization services remain external. This correction supersedes
the host-installer requirement in the historical planning sections below.

The canonical checkout is now on `feat/31-product-consolidation`. The core was
reconciled against common release `4d9a234`: 202 reviewed file changes/additions
retain the newer private product work and the public PostgreSQL-domain fix,
license packaging and SDK grants. The sole merge conflict combined domain-type
normalization with nullability metadata; a focused Java regression test is added
but remains unexecuted under the build restriction.

Console (including four pre-existing local edits), six selected plugins, one
DITTOE Runner, installer source and existing customer build/operation tooling
are now local here. The three finance SQL sources are in `database/finance/`.
The draft release flow snapshots one canonical repository, derives named contexts
from it, and requires the revised source-plan contract. Installer source and all
artifact downloads use the canonical product root/release repository; optional
GitHub authentication no longer requires two private-repository tokens. Console
runtime defaults no longer point to EA's development environment.

Imported directory rights checkpoints and the runner's original All Rights
Reserved text prevent accidental relicensing. Historical source checkouts remain
preserved during cutover, but new product development belongs here. No private
website, issuer/authority, purchasing or operator implementation was imported.

Verified so far: core/customer license source checks and 25 packaging tests, 34 customer health
assertions, two installer identity tests, canonical source-resolution/generated
Dockerfile checks including negative paths, PowerShell syntax, and whitespace.
These are static/source checks. No Maven/npm/Docker build, live SQL, commit, push,
deployment or publication has run.

The database source slice is now relocated: 63 retained migration inputs keep
their exact historical checksums; two private-only migrations are excluded;
fresh seeds omit obsolete backup objects and private registrations. The same
three finance files feed fresh-install and upgrade packaging. Finance uses the
configured runtime connection. Database fingerprints cover the new inputs, and
include dependencies are checked before packaging. See
[customer-database-packaging.md](customer-database-packaging.md). Source checks
pass, but the complete installer artifact check still fails for the absent
reviewed AdventureWorks dataset; isolated SQL integration remains unexecuted.

Customer documentation now includes the product guide, canonical source map,
database packaging notes and a build runbook. Console/installer/Runner readmes
point to this checkout. Native `LOCAL` invocation now rejects the unsupported
customer target instead of calling the excluded startup script. The six plugin
POMs and single Runner preserve current rights files, namespaced inventories
and dependency notices; generated plugin contexts carry the shared rights file.
The existing inspector supports selected customer JAR checks and portable legal
resource staging. Synthetic archive tests cover missing/conflicting grants,
invented SBOM grants, missing notices, malformed dependency identities, unsafe
archive paths and embedded drivers. No real customer artifact was inspected.

The Runner artifact contract now uses schema 2, exports the Engine driver/source/
notice and current legal resources, and verifies every payload size/hash plus
the sorted package digest. Docker, AMI and release-archive source consumers now
retain the full inventory. Forty-nine disposable assertions cover integrity
failures, the real archive copy and AMI list/quoting construction without builds,
AWS or dependency execution. See [runner-package.md](runner-package.md).
Installer/Event Manager propagation and effective Class-Path/shading still need
implementation; real package/image/AMI/runtime evidence remains unverified.

Remaining before completion: prove bootstrap/upgrade parity and finance
privileges; resolve sample-data rights/assets; finish release-verified customer docs;
verify all Java/Console/plugin/worker and
exact-artifact dependencies; preserve driver/source/notices through shading;
finish approved usage/wallet/settlement policy and implementation, Console UX and
private purchasing; supply approved EA trust assets; complete legal and release
gates. Do not claim complete source/build closure or enabled usage charging.

See [product-source-map.md](product-source-map.md) for current code locations.
The sections below retain the initial planning evidence and sequence; their
pre-migration paths describe the historical checkpoint, not current development
ownership. No component should acquire a second active source implementation.

Planning checkpoint: 2026-10-02. Owner: [#31](https://github.com/EveryArrow/everyarrow/issues/31).
Initial checkpoint was planning only. Subsequent #1/#32/#35 changes are recorded
below; no release or bulk source migration is claimed.

## Approved destination

`EveryArrow/everyarrow` becomes the canonical multi-language product repository:
existing core modules and SDKs, Console, selected product plugins, DITTOE Runner,
customer database/bootstrap/migrations, installer, Docker build and operational
tooling, tests and customer documentation.

Exclude the public website, homepage processing, private purchasing/licensing
services, signing secrets and unrelated internal systems. Keep canonical
registries, metadata, execution hooks, credit ledger, signing/verifying boundaries,
installer and staged Docker flow. Do not create replacement catalogs or runtimes.

Proposed layout preserves existing core module/artifact names and familiar
`console/`, `plugins/`, `tools/Java/dittoe-runner/`, `builds/` and `scripts/build/`
boundaries. Reviewed SQL may move to `database/` with one source consumed by
bootstrap and upgrade packaging. Existing applied migration IDs/checksums must be
preserved; incompatible changes require forward migrations.

The private engineering record contains the source-path inventory and checkout
evidence in `Documentation/ea-internals/flows/product-consolidation-plan.md` and
`product-migration-inventory.csv`. Public implementation issues below carry only
the customer-facing contract and public-safe dependencies.

## Work sequence

| Order | Owner | Outcome and gate |
| --- | --- | --- |
| 1 | [#31](https://github.com/EveryArrow/everyarrow/issues/31) | Reconcile exact source versions and dependency closure; preserve unrelated work. |
| 2 | [#1](https://github.com/EveryArrow/everyarrow/issues/1) | Ownership eligibility, unmodified ELv2, preserved Apache/upstream terms, notices/SBOM. |
| 3 | [#32](https://github.com/EveryArrow/everyarrow/issues/32) | Approved installation/worker identity and authorization protocol; private issuer remains outside customer code. |
| 4 | [#33](https://github.com/EveryArrow/everyarrow/issues/33) | Approved usage/accounting contract integrated at ServiceCall, DITTOE and Perch boundaries. Private purchasing and accounting supply their existing shared contracts. |
| 5 | [#34](https://github.com/EveryArrow/everyarrow/issues/34) | Console migration and backend-driven activation/usage/recovery UX. |
| 6 | [#35](https://github.com/EveryArrow/everyarrow/issues/35) | Closed customer build input boundary, bootstrap/upgrade parity and one runner artifact. |
| 7 | [#36](https://github.com/EveryArrow/everyarrow/issues/36) | Exact artifact integration/security/license gate; publication needs separate authorization. |

Inventory, eligibility review and source isolation can proceed before commercial
decisions; dependent accounting behavior still requires approved policy. The
installation lifecycle is now approved and implemented in source under #32. Console source
relocation need not wait for payment implementation, but final UX depends on its
public contract. Packaging design starts early; final verification follows all
consumers. No broad cloud-deployment framework is a prerequisite.

## Product invariants and unresolved decisions

Every product installation requires authorization, including development.
Creation/configuration is free. Defined product usage consumes credits in every
environment, including Perch monitoring development environments. Apache-licensed
module rights remain intact; product policy must not silently rewrite those grants.

Confirmed direction and remaining decisions:

- Confirmed 2026-10-02: every machine must receive explicit authorization before
  acting as an Event Manager or DITTOE client under the customer's entitlement.
  Controller authorization does not automatically authorize another worker machine.
- Confirmed 2026-10-02: DITTOE credits must scale with transferred row volume;
  a billion-row transfer must cost more than a thousand-row transfer. This does
  not select a rate, counting boundary or failure/retry policy.
- Approved 2026-10-02: durable installation ID and machine key, separate worker
  enrollment, finite EA-signed deadlines, verified-customer recovery and approved
  transfer/replacement with predecessor revocation. See
  [installation authorization](installation-authorization.md).
- Customer wallet and per-installation allowance policy.
- Private provider and commercial durations remain pending. Clients consume
  signed renewal/expiry/grace deadlines; there is no indefinite offline grant.
- Billable units, failure/partial-success/retry and nested-call charging.

Per-machine authorization, its lifecycle contract and row-volume-sensitive DITTOE
usage are confirmed. Billing details remain pending, not defaults selected by silence. Andy has
deferred the billing interview to round 2. Commercial details remain
private. No hidden telemetry or destructive remote controls are permitted. A
customer-controlled host cannot guarantee unbypassable identity or local accounting.

## License transition and release truth

Current LICENSE files remain effective. Future eligible first-party product code
uses unmodified [Elastic License 2.0](https://www.elastic.co/licensing/elastic-license)
under #1; `utilities/` and `dittoe-schema/` keep Apache-2.0 and upstream materials
retain their terms. Authorization/credit protocol and commercial terms are separate
from the license text. Ownership, dependency and redistribution checks precede
distribution; this plan is not legal approval.

The published v0.6.0 release is historical and is not retroactively relicensed.
Neither issue closure nor a local document proves implementation or release.

## Planning evidence and next step

Static inspection found differing public/private core files, separate Console and
runner inputs, six selected customer plugins, health-test dependencies on excluded
internal contracts, and separate fresh-install/upgrade SQL lists. The credit gate
defaults to allowing; pipeline credit interfaces alone do not establish runtime
integration. The customer bootstrap and existing finance-ledger target differ.
These require reviewed follow-up, not a bulk directory copy. Round 1 under #35
now derives health-test inputs from the selected product surface and removes
excluded internal contracts from that customer build path. Focused static checks
pass; Java/Docker verification and the remaining consolidation work are pending.

Next: continue the independent consolidation work using #31 and the private
inventory; defer billing-policy implementation and questions to round 2.
Recheck checkout and dirty state,
preserve sources of truth, and keep issues current. The initial checkpoint was
planning only. Andy subsequently requested implementation changes; unresolved
billing decisions still block dependent accounting behavior. The approved
identity client now needs EA service/key assets and integrated validation. No commit, push, builds,
publication or repository archival has been authorized.

## Licensing preparation checkpoint

Under #1, the authoritative unmodified ELv2 text, license/SBOM packaging checks
and core legal-bundle interface are prepared. Newly authored tooling in
`scripts/` uses ELv2; existing core grants remain unchanged pending entity and
contribution rights paperwork. Apache SDK terms and metadata are preserved and
made explicit in package inputs. See [licensing-review.md](licensing-review.md).
This updates the initial planning-only checkpoint without claiming source
migration, completed customer packaging, runtime enforcement or legal approval.

## Installation authorization checkpoint

#32 adds the canonical `installation-authorization` client and adapts the current
private core, runner, Perch and installer consumers without duplicating core
source. Authorization is independent of credits. Client source and focused tests
are written; Java compilation/tests and Docker activation/upgrade evidence remain
pending. Empty release trust intentionally prevents customer distribution until
approved EA assets and actual private-service integration are supplied. See the
[client contract](installation-authorization.md). Billing policy remains round 2.
