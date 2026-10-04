# EveryArrow Release Ledger

This file tracks the work committed after the last public EveryArrow release
that is eligible for the next public source or Docker distribution.

## Inclusion rule

The baseline is
[`v0.6.0`](https://github.com/EveryArrow/everyarrow/releases/tag/v0.6.0),
published July 31, 2026 at 05:15 UTC from commit
`579ce3bb2d17d93a4bf934aa6f426298f35c413b`.

An entry is included below only when its implementation is reachable from one
of these committed `dev` branches:

| Source | Reviewed `dev` commit | Public role |
| --- | --- | --- |
| `EveryArrow/everyarrow-private` | `e5bb6499472c462306a4a44e175cfc2ff3b5d4f4` | Event Manager, DITTOE, and Utilities source candidate |
| `EveryArrow/ea-internals` | `4e5260d23379dee5da475d9dde3fe6f8aa7c5770` | Selected public plugins, DITTOE runner, packaging, release, and QA tooling |

Issue state and release state are different. An open issue can have a useful
committed implementation slice, but unfinished acceptance criteria remain open.
A closed issue is not listed unless its implementation is present on `dev`.

## Unreleased

### Event Manager and Utilities

Work committed to `EveryArrow/everyarrow-private/dev`:

- [`everyarrow-private#6`](https://github.com/EveryArrow/everyarrow-private/issues/6)
  - **Closed; committed in `3b7d0ec`.** License-hygiene validation now ignores
  checkout newline conventions while continuing to detect substantive license
  text changes.

- [`everyarrow-private#7`](https://github.com/EveryArrow/everyarrow-private/issues/7)
  - **Open; implementation slice committed in `e5bb649`.** Utilities now has a
  provider-neutral Gemini client, provider selection, factory wiring, structured
  response handling, documentation, and focused tests. The issue remains open,
  so this entry does not claim that every downstream Gemini integration is done.

- [`everyarrow-private#8`](https://github.com/EveryArrow/everyarrow-private/issues/8)
  - **Closed; committed in `e5bb649`.** Event Manager establishes the Perch
  lifecycle before lazy plugin handler resolution so constructor and resolution
  failures can be recorded as failed executions.

- [`EveryArrow/everyarrow#10`](https://github.com/EveryArrow/everyarrow/issues/10)
  - **Open; partial implementation committed in `d2a0caf` and `b4f3be2`.** The
  ServiceCall runtime gained typed execution status and failure models, stronger
  queue failure propagation, managed plugin-handler contracts, and safer AI
  client failure handling. The broader host-owned terminal-outcome contract
  remains open.

Additional committed core change without a governing issue reference:

- `5d2ce4f` propagates canonical project scope through Event Manager security
  authorization. This needs a public issue link before the release ledger can
  treat it as fully issue-governed work.

### Public runtime components sourced from ea-internals

The committed `everyarrow-public` surface packages these `ea-internals/dev`
components with the public Event Manager image:

- Security plugin
- Perch plugin
- EveryArrow Console plugin
- DITTOE Swarm Controller plugin
- Foundry plugin
- Plugin Health Monitor

The public distribution also uses the DITTOE runner and the PowerShell
release/export/restore and Playwright QA tooling from `ea-internals/dev`.
Marketing, BrowBot, EA Operations, proprietary connectors, credentials, and
customer-specific deployment machinery are outside this public surface.

#### Platform and plugin behavior

- [`ea-internals#16`](https://github.com/EveryArrow/ea-internals/issues/16)
  - **Closed; committed in `1f18aae5`.** Foundry SQL templates now follow the
  canonical Utilities SQL-generation contract.

- [`ea-internals#36`](https://github.com/EveryArrow/ea-internals/issues/36)
  - **Closed; committed in `3c5d0933`, `ae28dabd`, and `f3db2aa9`.** Security
  adds the Billing Manager signup role while preserving role-template and
  mutable-role ownership policy.

- [`ea-internals#37`](https://github.com/EveryArrow/ea-internals/issues/37)
  - **Closed; committed in `8847a730`.** Perch classifies execution traffic and
  supports authoritative internal-traffic filtering.

- [`ea-internals#38`](https://github.com/EveryArrow/ea-internals/issues/38)
  - **Closed; committed in `0260ab10`.** Security prevents deletion of
  installer-bootstrap principals.

- [`ea-internals#40`](https://github.com/EveryArrow/ea-internals/issues/40)
  - **Open; substantial implementation committed.** The platform project root
  is product-neutral, Foundry configuration is normalized behind that identity,
  and Docker/Console packaging uses committed-source isolation. Additional
  development and packaging refinements remain tracked by the open issue.

- [`ea-internals#41`](https://github.com/EveryArrow/ea-internals/issues/41)
  - **Closed; committed in `833774bc`.** Projects can own connection
  associations and safely copy connection configuration through Event Manager.

- [`ea-internals#42`](https://github.com/EveryArrow/ea-internals/issues/42)
  - **Closed; committed in `52bc6160` and `f5be0b99`.** DITTOE orchestrations
  and pipelines are project-owned, with their mutation routes exposed through
  the Console plugin.

- [`ea-internals#43`](https://github.com/EveryArrow/ea-internals/issues/43)
  - **Closed; committed in `d4eeed14`.** Foundry exposes project-scoped service
  browsing and immutable, versioned deployment artifacts.

- [`ea-internals#44`](https://github.com/EveryArrow/ea-internals/issues/44)
  - **Closed; committed across `cb77eb40`, `157ffd36`, and `6acb2dda`.** Perch
  records authoritative project correlation and preserves that observability
  through the Console and database migration path.

- [`ea-internals#45`](https://github.com/EveryArrow/ea-internals/issues/45)
  - **Closed; committed in `6e786526` and `bfb974ae`.** Security supports
  project-scoped role assignments and principal-key projection through the
  public Console surface.

Committed Console/Foundry plugin fixes are additionally governed by
[`everyarrow-ui#133`](https://github.com/EveryArrow/everyarrow-ui/issues/133)
for database-authoritative navigation and
[`everyarrow-ui#153`](https://github.com/EveryArrow/everyarrow-ui/issues/153)
for canonical Foundry project identity.

#### Packaging, runner, release, and QA operations

- [`ea-internals#39`](https://github.com/EveryArrow/ea-internals/issues/39)
  - **Closed; committed in `b064035c`.** Public plugin release workflows consume
  the public dependency repository from `main`.

- [`ea-internals#46`](https://github.com/EveryArrow/ea-internals/issues/46)
  - **Open; multiple release slices committed.** The PowerShell release path
  builds from isolated committed sources, packages allowlisted database
  migrations, creates versioned application images, preserves shared data, and
  archives a portable release before local retention. The current committed
  controller retains one successful local Docker application release, not the
  historical five-release policy still named in the issue.

- [`ea-internals#51`](https://github.com/EveryArrow/ea-internals/issues/51)
  - **Open; staged controller committed.** The PowerShell workflow now records a
  stable stage graph, fingerprints reusable outputs, supports targeted rebuilds
  such as Console, Perch, or one image, and can resume downstream release work.
  The issue remains open pending final workflow acceptance and documentation.

- [`ea-internals#54`](https://github.com/EveryArrow/ea-internals/issues/54)
  - **Open; initial rename committed in `8a3dc480`.** The Java module,
  entrypoint, Maven artifact, JAR, Docker packaging, and current documentation
  use DITTOE Runner. Legacy deployed TAP runtime names remain intentionally
  deferred for a compatibility migration.

- [`ea-internals#55`](https://github.com/EveryArrow/ea-internals/issues/55)
  - **Open; Event Manager source-build path committed and exercised.** Docker
  builds Event Manager and the selected plugins from exact committed source in
  builder stages instead of consuming a stale installer JAR. The issue remains
  open for the complete multi-image reproducibility contract.

- [`ea-internals#56`](https://github.com/EveryArrow/ea-internals/issues/56)
  - **Closed; committed in `7cbcf90d` with QA follow-up `a79af9f1`.** Foundry is
  required by the public surface, the packaged plugin-integrity manifest must
  exactly match that surface, `/ready` must report `ready: true`, and the full
  retained release QA run passed all 16 scenarios.

### Deliberately excluded issue activity

The following are not release entries:

- `ea-internals#47` was folded into #46 and owns no independent implementation.
- `ea-internals#52` proposes changelog automation but has no committed `dev`
  implementation yet.
- `ea-internals#53` was closed as a duplicate and explicitly owns no code.
- Open connector documentation/import issues without matching `dev` commits are
  not listed as delivered work.
- Marketing, BrowBot, CRM, website, and other internal-only issues are excluded
  because their components are not in the committed `everyarrow-public` runtime
  surface.

## Preparing the next published version

Before publishing this section as a versioned release record:

1. Refresh both `dev` SHAs and remove any entry no longer reachable from the
   frozen release candidate.
2. Confirm that every open issue is described as partial rather than complete.
3. Create or associate a governing public issue for any unlinked committed
   change.
4. Run the public-release security gate against the exact candidate SHA.
5. Freeze this section under the new version and link its GitHub release tag.

## Uncommitted licensing preparation, 2026-10-02

This is a working-tree checkpoint under
[#1](https://github.com/EveryArrow/everyarrow/issues/1), not an inclusion-ledger
entry or a published license transition. Ownership paperwork remains unfinished.
Existing core BUSL-1.1 and Apache grants remain effective. Newly authored product
packaging checks under `scripts/` use unmodified ELv2. Historical v0.6.0 license
documents are retained in `licenses/historical/v0.6.0/`.

Module-specific JAR licenses/notices, dependency inventories, core bundle checks
and the core Docker example are prepared. Source checks and focused Python tests
can be run without building. Maven/npm/Docker builds and exact final customer
artifacts have not been validated in this slice. Console, plugins, runner,
installer, image-base and dataset obligations remain #31/#35/#36 dependencies.
See `docs/licensing-review.md` for evidence and exact remaining commands.

Before distribution, complete rights review, apply the approved grant only to
eligible material, review separate commercial documents privately, and verify
every supported exact package. Engineering checks do not approve contract text
or declare this working tree released.
