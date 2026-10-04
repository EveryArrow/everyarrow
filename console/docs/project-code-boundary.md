# Future project Code boundary

Issue: EveryArrow/everyarrow-ui#143  
Parent epic: EveryArrow/everyarrow-ui#136

## Current product boundary

The project workspace has a typed `code` capability, but the capability is off
by default. When it is off, the tree builder omits the Code node entirely. The
console must not show a dead or "coming soon" editor action, accept source code,
write to GitHub, or execute an override until a later implementation issue
defines and enables those behaviors.

The existing `ProjectWorkspaceCapabilities` contract is the only UI gate. A
future capability provider may set `code: true`; the generic workspace tree and
URL/tab state can then expose the existing `code` node identifier without a
hard-coded navigation path. Enabling the bit alone is not authorization to ship
an editor or execution path.

## Proposed Foundry override model

A generated Foundry function has two distinct layers:

1. An immutable generated base artifact owned by Foundry. Its generator
   version, input model version, content hash, and generated artifact version
   identify exactly what was produced.
2. A versioned override module containing only explicitly supported pre- and
   post-processing hooks. The override references the base artifact rather than
   copying or editing it.

The hook contract must define typed inputs, typed outputs, error behavior,
timeouts, allowed libraries, and unsupported operations. The console may offer
starter code for those contracts, but must not present the generated base as an
editable file. A future design may add a full generic-function replacement only
after a separate execution and compatibility review; it is not implied by the
pre/post hook model.

## Repository destination and provenance

Repository placement is project configuration, not browser-local state. The
destination consists of an approved repository identity, branch policy, and a
project-relative path. GitHub credentials remain in the server-owned Security
and connection model; the browser never receives a repository token.

Every saved version must record at least:

- platform `project_id` and Foundry function/artifact identity;
- base artifact version, generator version, and base content hash;
- override manifest version and hook contract version;
- repository identity, relative path, commit SHA, and parent commit SHA;
- lifecycle state (`DRAFT`, `VALIDATED`, `ACTIVE`, or `SUPERSEDED`);
- authenticated principal, validation result, and timestamps.

Saving a draft and activating an override are separate operations. Source is
durable only after the server confirms its repository commit and returns the
commit provenance. The console does not retain an unpublished source buffer as
the authoritative version.

## Validation and execution boundary

The console is an editor and review client only. A server-side Foundry service
must validate the manifest and hook contract, resolve the pinned base artifact,
compile or type-check the source, run focused tests, and produce an immutable
validation result. Validation runs in a constrained build environment with
explicit dependency, network, filesystem, secret, CPU, memory, and time limits.

Only a successfully validated immutable version may be promoted to `ACTIVE`.
Runtime execution continues through the normal Event Manager registry and
Foundry handler boundary; the console must not add a direct code-execution or
one-off deployment route. Security, audit, observability, and failure handling
therefore remain on the same ServiceCall path as generated Foundry functions.

## Safe rollback

Activation changes an explicit pointer to a validated version; it does not
overwrite a prior active version. Rollback moves that pointer to a previously
validated commit/artifact pair after compatibility checks. Prior source,
validation results, generated base artifacts, and audit records remain
immutable. Regeneration creates a new base version and requires the override to
be revalidated against that version before promotion.

If validation, repository write, activation, or rollback fails, the currently
active version remains unchanged and the console keeps the actionable error
visible. No partial operation may silently become active.

## Deferred implementation

This boundary intentionally does not provide:

- a code editor or source-diff UI;
- a GitHub write service or credential flow;
- generic-function override execution;
- dependency installation or arbitrary build commands;
- a capability provider that enables the Code node.

Each requires a focused issue, threat review, backend contract, and tests before
the `code` capability can be enabled in any environment.
