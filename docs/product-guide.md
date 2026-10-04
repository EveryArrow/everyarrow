# EveryArrow product guide

`EveryArrow/everyarrow` is the canonical source for the customer Docker product:
core Java modules, React Console, selected plugins, DITTOE Runner, installer,
database inputs and release tooling. The public website, homepage processing,
payment processing and EA's private signing/authorization services are separate.

This is a local consolidation checkpoint, not a published or verified release.
Source relocation is implemented, but product rights, authority assets, final
usage policy and integrated distribution tests remain incomplete. Start with
[the source map](product-source-map.md) to inspect code, and
[the consolidation plan](product-consolidation-plan.md) for remaining work.

## What runs

The Console calls Event Manager. Selected plugin JARs run inside that host;
they are not separate services. PostgreSQL holds product registry, security,
pipeline, Perch and finance objects. Artemis delivers worker messages. The
DITTOE Runner is a separate process that supervises pipeline child JVMs.
The [selected surface](../builds/event-manager-surfaces/everyarrow-public.json)
owns plugin selection; each plugin's source metadata owns its runtime contract.

```mermaid
flowchart LR
    Console --> EM[Event Manager with selected plugins]
    EM --> DB[(Product PostgreSQL)]
    EM --> Broker[Artemis]
    Broker --> Worker[DITTOE Runner and Engine]
    EM -. installation authorization .-> Authority[EA authorization service]
    Worker -. installation authorization .-> Authority
```

The diagram describes runtime boundaries. The EA service is a private external
dependency, and its production endpoint/keys are not present in this candidate.

## Docker distribution and source builds

The approved customer path is Docker and Docker Compose. The Console, Event
Manager with its selected plugins, Runner and supporting services run in
containers. Required first-run configuration, database and identity tasks also
belong in containers. Customers must not need host Node, Java, Maven, npm or a
mandatory setup CLI. Release images and Compose configuration are the intended
distribution, with customer data and machine identity in durable volumes.

Existing deployment-generation source is
[`builds/everyarrow-installer/bin/create-everyarrow.mjs`](../builds/everyarrow-installer/bin/create-everyarrow.mjs).
It currently requires host Node and invokes host Maven by default. That path
does not yet meet the Docker customer contract. It supports `init`, `doctor`,
`up`, `down` and `logs`; its `--help` lists options.
It resolves Console, plugins and worker releases from one product repository.
GitHub authentication is optional for public assets and may be needed for an
authorized private release. Historical releases are not proof that the
consolidated candidate's assets are available there.

Local installation currently requires reviewed platform seed SQL and
AdventureWorks data, appropriate release assets and approved authorization
trust configuration. Missing SQL or sample-data inputs fail explicitly. The
AdventureWorks artifact is still absent because redistribution provenance and
rights are unresolved. A generated Compose file is not a completed installation.
See [database packaging](customer-database-packaging.md).

Release engineers use the existing
[`scripts/build/ea-build.ps1`](../scripts/build/ea-build.ps1) entrypoint for
authorized source builds. `EA_BUILD_PRODUCT_ROOT` selects one canonical checkout;
the staged controller snapshots committed Git inputs. `-AllowDirty` does not
include uncommitted edits. Console/plugin contexts derive from that snapshot.
Both build and runner targets are explicit `DOCKER`/`EC2` choices. Native
development startup remains in the private development tooling.
Use [the build runbook](../scripts/build/README.md) for Docker/EC2 targets and
machine-local configuration. Build, deployment and publication are separate
operator actions; none has been executed in this consolidation work.

## Machine authorization and credits

Installation authorization and credits are separate. Every Event Manager and
worker machine requires its own authorized installation, including free local
development. A controller cannot authorize another worker by dispatching a job.
Docker images contain source/binaries, not customer machine keys or reusable
authorization state. Identity is created at runtime in private durable storage,
with separate Event Manager and worker volume mounts.

Preserve those volumes across restart and image replacement. Do not clone an
installation's key/state onto another machine. Transfer, replacement and lost-key
recovery require EA's approved customer-verification procedure. Commands that
delete volumes, including a fresh-reset workflow, can remove identity and product
data. Review them against the installed system before use. See
[installation authorization](installation-authorization.md) for the protocol,
persistence and recovery boundaries.

Approved product direction keeps creation/configuration free and meters defined
usage in every environment. Perch monitoring development is usage. The current
credit factory defaults to `allowing`; finance source presence does not prove
active charging. Units, failure/retry/nesting, wallet, allowance and settlement
rules remain unfinished, as does direct/worker row-sensitive metering. `local`
credit mode does not establish a completed commercial contract or reviewed
finance permissions. Backend enforcement is required; Console controls are not
the security boundary.

## Troubleshooting and support evidence

Use the generated installation's `doctor`, health/readiness and logs to locate
the failed boundary. Record release/version, artifact digests, target, readiness
result and sanitized error. Keep machine keys, tokens, environment secrets and
customer data out of source and public issues. Authorization failures require
trust/configuration/state review; credit failures require finance/policy review;
migration checksum mismatches require historical input review. Do not reset
identity or rewrite applied migration hashes to hide an error. Broker disconnects
and active long pipelines do not themselves prove a dead worker; the runner's
lifecycle and health contract distinguishes these states.

Event Manager defaults to `INFO` logging. Generated Docker installations and
release overlays retain approximately 20 GiB of its console history: five
files of up to 4 GiB, including the current file. DITTOE Runner retains its
existing separate limits. These limits apply in development and production;
they do not reserve disk space. Application rolling files are separate from
Docker console logs. Rebuild Event Manager to pick up its default level and
recreate its container to apply Docker rotation; a restart alone does not change
an existing container's log limits. Cleanup and virtual-disk compaction are
separate operator actions, not part of a source edit.

## License and dependency evidence

Current files govern source: eligible product ELv2 adoption is planned, core
grants remain BSL, utilities/schema/SDKs retain Apache, and imported material
has rights checkpoints or original terms. See [LICENSES.md](../LICENSES.md) and
[the licensing review](licensing-review.md). An execution entitlement does not
replace source or third-party terms.

Core, selected plugin and worker Maven packaging now has namespaced legal
resources and dependency inventories. The existing source/artifact inspector
supports `--customer-source` and `--customer-artifacts` for the selected plugins
and single Runner; see the licensing review for exact commands. These settings
have not been verified in real built customer JARs or image layers. The
[Runner package contract](runner-package.md) now exports and inventories the
separate driver/source/notice and legal resources; Docker, archive and AMI
source consumers retain them. Installer/Event Manager propagation, effective
Class-Path/shade exclusions and exact artifact validation remain incomplete.
Console npm/assets, datasets and
container bases need their own reviewed inventories. Required exact-artifact
and runtime evidence is tracked in product issue #36; this candidate is not
ready for public distribution.
