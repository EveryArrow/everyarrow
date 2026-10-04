# Product source locations

The canonical development root is this `everyarrow` checkout. This is a local,
source-consolidation checkpoint committed locally; no image or release is verified.

| Concern | Canonical source | Start here |
| --- | --- | --- |
| Event Manager credit admission and settlement | `event-manager/src/main/java/com/everyarrow/eventengine/core/credits/` | `ExecutionCreditHook.java`, `ExecutionCreditGateFactory.java`, `DbExecutionCreditGate.java`, `ExecutionCreditContextResolver.java` |
| Current credit calculation | Same credits package | `DefaultExecutionCreditPolicy.java`; current constants are not approved final commercial policy |
| Installation admission | `event-manager/src/main/java/com/everyarrow/eventengine/core/hooks/` | `InstallationAuthorizationHook.java` |
| Runtime hook order | `event-manager/src/main/java/com/everyarrow/eventengine/boot/` | `Engine.java`: principal security, installation admission, then credits |
| Shared installation client | `installation-authorization/src/main/java/com/everyarrow/installation/` | `InstallationAuthorization.java`, `InstallationStore.java`, `InstallationLifecycleClient.java` |
| Customer-local finance SQL | `database/finance/` | Ledger, status services, then license-import SQL; same files selected by bootstrap and upgrades; runtime privileges still pending |
| Database bootstrap and upgrade order | `builds/everyarrow-installer/seed-sql/`, `scripts/database-upgrades/` | See `docs/customer-database-packaging.md`; historical migration checksums are preserved |
| Direct DITTOE execution | `dittoe-engine/src/main/java/com/everyarrow/dittoe/pipelines/execution/` | `PipelineRunApplication.java`, `UniversalRunnerTemplate.java` |
| Worker process and child JVM | `tools/Java/dittoe-runner/src/main/java/com/everyarrow/dittoe/swarm/runner/` | `DittoeRunner.java`, `handler/RunPipelineHandler.java` |
| Complete Runner artifact package | `scripts/build/` | `Build-EveryArrowDittoeRunnerArtifact.ps1`, `lib/EveryArrowDittoeRunnerArtifact.psm1`; see `docs/runner-package.md` |
| React Console | `console/` | `src/`, runtime `public/config.js`, Vite/TypeScript build configuration |
| Customer plugins | `plugins/` | Six modules selected by `builds/event-manager-surfaces/everyarrow-public.json` |
| Installer | `builds/everyarrow-installer/` | `bin/create-everyarrow.mjs`; identity volumes and configuration live here |
| Docker source/release flow | `scripts/build/` | `Invoke-EveryArrowDockerStagedRelease.ps1`, `Invoke-EveryArrowDockerRepackage.ps1`, `lib/EveryArrowDockerSourceBuild.psm1` |
| Product use and installation documentation | `docs/` | `product-guide.md`, `installation-authorization.md`, `customer-database-packaging.md` |
| Technical reference application | `docs/reference/` | Existing Docusaurus docs/OpenAPI/source; imported rights checkpoint and reference accuracy review remain pending |
| Operating delivered Docker releases | `scripts/docker/` | `ea-docker-start.ps1`, `Rename-EveryArrowDockerApplicationRelease.ps1` |
| Source and existing JAR legal inspection | `scripts/` | `check_licenses.py`; `--customer-source` and `--customer-artifacts` include selected plugins and Runner |

The draft customer build consumes one committed product snapshot and derives
Console/plugin/runner contexts from it. A dirty checkout is not included by
`-AllowDirty`; source must be intentionally committed before artifact verification.
Old source manifests must be regenerated for the single-repository contract.

The public website, homepage processing, private purchase and signing/authority
services are excluded. Historical sibling checkouts are retained during the
cutover; do not maintain a second product implementation there.

Private website, CRM, authority, business services and EA/Codex operations have
one repository owner: `EveryArrow/everyarrow-internal` (renamed UI repository).
Its `Documentation/ea-internals/` folder retains the historical name for links.
The private local checkout is now `../everyarrow-internal`, matching its GitHub
name. The atomic rename preserved its Git commit, branch, origin and source files.
Migration evidence and remaining path validation are recorded in
EveryArrow/everyarrow-internal#230.

## Enforcement and remaining work

Installation authorization and usage credits are separate. The shared trust
bundle intentionally has no production endpoint/keys yet, and customer releases
must fail closed until approved EA assets are provided. A controller does not
authorize a separate worker machine.

Existing credit hooks, ledger safety and installation admission are now together
in the canonical source. Universal usage metering is unfinished: the factory
still defaults to allowing, row-sensitive DITTOE/direct-worker metering is not
integrated, and final units/failure/retry/nesting/wallet rules remain pending.
No developer should treat source presence as proof of active billing.

The product guide and build runbook now describe the canonical sources and current
installation boundaries. Database execution/privileges, complete release docs, shaded-driver/legal closure,
approved authority assets, Console licensing UX and purchasing remain open under
the existing issues. Java, Console and Docker validation remains Andy-run.
