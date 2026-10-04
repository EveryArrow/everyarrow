# AGENTS.md

Scope: repository root for the canonical EveryArrow multi-language product.

## Approved consolidation direction

EveryArrow/everyarrow#31 owns the transition described in
`docs/product-consolidation-plan.md`. This repository is the approved canonical
product source owner, including Console and customer Docker build/operation
source. Core reconciliation and selected customer-source relocation are now
local here. The draft packaging flow consumes this single checkout; database
closure and integrated verification remain unfinished. Historical checkouts and
published artifacts remain separate evidence; do not claim a verified release.
Preserve existing Apache-2.0 boundaries and third-party obligations. ELv2 adoption
for eligible product code is planned under #1; current LICENSE files still apply.

## Module boundaries

- `event-manager` owns transport adapters, registry orchestration, hooks, and the unified ServiceCall execution model.
- `dittoe-schema` owns the runtime-independent DITTOE grammar and Pipeline Metadata Document.
- `dittoe-engine` owns DITTOE pipeline execution and connector behavior.
- `utilities` owns reusable, product-independent infrastructure primitives.
- Include the customer Console and reviewed customer packaging tools. Exclude
  the website, homepage processing, private purchasing/licensing services,
  signing secrets, and unrelated internal systems.

Read the nearest module `AGENTS.md` before changing module code. Preserve the existing artifact coordinates and module-specific licenses.

Use `docs/product-source-map.md` for current source locations. Preserve directory
rights checkpoints on imported source; root/scripts licenses must not silently
relicense it. Do not maintain product patches in historical sibling checkouts.

## Build

Use Java 21. The root Maven reactor orders shared modules before their consumers. Add focused tests when behavior changes, then validate the affected module and the root reactor in proportion to risk.

## Documentation owners

Customer guides and reference belong in `docs/`; the imported Docusaurus technical
reference is `docs/reference/`. EA/Codex plans, business services, authority and
private operational scripts belong in `../everyarrow-internal`. Relocation does
not establish licensing eligibility or verified release readiness.
