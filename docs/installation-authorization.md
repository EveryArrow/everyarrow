# Installation authorization

Contract approved by Andy on 2026-10-02. Owner: [#32](https://github.com/EveryArrow/everyarrow/issues/32).
The customer client is implemented in `installation-authorization/`. Current
production assets are intentionally absent: the resource bundle has no endpoint
or keys. Customer distribution must wait for the approved EA assets, private
service compatibility and integrated validation. This document does not claim a
deployed registration service or a completed release.

## Ownership and authorization

The customer owns the entitlement. Each machine acting as an Event Manager or
DITTOE worker must enroll, including free local development installations.
Controller dispatch does not authorize another worker. The release currently
keeps Event Manager and runner identities in separate persistent volumes so
neither role silently inherits the other's grant. EA can authorize both scopes
for a registered identity when appropriate; the customer cannot add scope.

Installation authorization and credit balances are separate. Authorization
permits product admission; the existing credit gate and ledger independently
decide usage reservation/settlement. Activation never mints credits. Creation
and configuration remain free; defined usage, including Perch development
monitoring, consumes credits under #33. This change does not set prices, units,
allowances or replace the existing credit implementation.

`InstallationAuthorization` owns customer-side validation and state. Event
Manager runs its admission hook after principal security and before credit
reservation. DITTOE checks both the application entry and direct runner entry;
the worker checks before claiming and starting a pipeline. Ordinary principal
security still applies to activation and recovery services. Built-in control
handlers are exempt by resolved handler class, not caller-supplied names.
Trusted security resolution, read-only readiness probes and already-admitted
Perch completion retain their existing internal execution path. New Perch work
is subject to admission. Denial does not cancel an already-running pipeline.

## Identity persistence

Set `EA_INSTALLATION_STATE_DIRECTORY` to private durable storage. Initialization
creates one random Ed25519 machine key pair and one installation ID. Existing
`EA_EXECUTION_INSTALLATION_ID`, if supplied on first initialization, is retained;
later conflicting values deny access. Requests cannot override the runtime ID.

`installation-state.json` stores keys, the current signed response, sequence,
pending request, deactivation/revocation and observed-time state. It is private
customer runtime data, never source, image content or a release artifact. The
client uses an exclusive lock, restrictive permissions and atomic replacement.
Missing configuration, corrupt state, unsafe paths and unsupported private
storage fail closed. Corrupt state is never silently regenerated. Local clock
rollback below the persisted observation denies work; correct the clock before
retrying. Host administrators can still roll back or alter code and storage.

The generated installer Compose uses `event-manager-identity` and
`dittoe-runner-identity` volumes mounted at `/var/lib/everyarrow/identity`. A
one-shot permissions initializer makes them writable only by their runtime
owners. Restarts and image upgrades preserve these volumes. Do not delete them
with `compose down --volumes` during an ordinary upgrade. Existing installations
need their Compose configuration regenerated/reconciled to add these mounts;
this migration has not been exercised against a running installation.

## Lifecycle

| Event | Required behavior |
| --- | --- |
| Restart or upgrade | Reuse durable identity and signed authorization. |
| Additional worker or physical/virtual machine | Create its own identity and enroll with EA. No controller-token inheritance. |
| Clone used concurrently | Enroll separately. A complete copied state is indistinguishable locally; an offline clone can work until signed deadlines. |
| Transfer or replacement | EA verifies the customer, authorizes the destination and revokes the predecessor in its authoritative records. |
| Loss of old identity/key | Start verified-customer recovery with a newly created identity. Possession of the old key is not required. EA links/revokes the predecessor. |
| Local deactivation | Immediately refuse new protected work, retain all data and allow control/recovery. A fresh EA recovery/transfer response is required to reactivate. |
| Signed revocation | Persist a higher-sequence revoked response. Ordinary renewal or old tokens cannot undo it. |
| Authority outage | Continue only within signed validity/grace. No automatic extension or indefinite offline authorization. |

The private authority owns customer verification, enrollment decisions, atomic
sequence allocation, predecessor linkage and revocation. The public client does
not implement those records. For a new replacement identity, sequence starts
from its own authority-managed history. `replacesSequence` refers to the previous
authorization for the receiving identity; cross-machine predecessor linkage is
an additional private authority transaction, not a claim that copying a token
proves the old host stopped.

## Signed protocol v1

Use the existing compact `base64url(header).base64url(payload).signature`
Ed25519 format. Header `alg` is `Ed25519`; `kid` selects a release-trusted EA key.
Inline/remote key overrides, duplicate JSON fields, unsupported versions,
noncanonical encoding, excessive sizes and invalid signatures are rejected.

Required signed payload fields:

| Fields | Meaning |
| --- | --- |
| `version=1`, `type=installation_authorization`, `issuer=EveryArrow` | Protocol and authority. |
| `customerId`, `entitlementId` | EA customer and entitlement references; no balance. |
| `installationId`, `machineKeySha256` | Durable ID and SHA-256 of X.509 DER machine public key. |
| `scopes` | Nonempty unique subset of `event_manager`, `dittoe`. |
| `sequence`, `replacesSequence` | Positive increasing issuance sequence; prior local sequence for authorized recovery/transfer. |
| `status` | `active` or `revoked`. |
| `issuedAt`, `validFrom`, `renewAfter`, `expiresAt`, `graceUntil` | EA-signed UTC times; `validFrom <= renewAfter < expiresAt <= graceUntil`. No client-selected durations. |
| `action`, `requestId` | `ACTIVATE`, `RENEW`, `RECOVER`, `TRANSFER` or `DEACTIVATE`, matched to a persisted request nonce for active responses. |

The client signs request proof containing its public key, ID, fingerprint,
sequence, action, nonce and request time. It never transmits its private key.
Higher-sequence signed revocation may arrive without a pending request. Exact
reimport of the current token is idempotent; lower or conflicting equal sequence
is rejected. Revocation/deactivation persists across restarts. Local replay
protection assumes preserved state, not an untamperable customer host.

| State | Work admission |
| --- | --- |
| `unregistered` | Denied; activation/recovery/status remain available. |
| `active` | Allowed for signed scopes until `renewAfter`. |
| `renewal_pending` | Allowed; an explicit renewal is due, before `expiresAt`. |
| `grace` | Allowed only before signed `graceUntil`. |
| `expired` | Denied; includes not-yet-valid, withdrawn trust and invalid cached authorization. |
| `revoked` | Denied until approved recovery/transfer. |

## Trust, renewal and revocation

`META-INF/everyarrow/installation-authority.json` is a release-owned resource.
Its version is 1, issuer is `EveryArrow`, endpoint is an approved HTTPS origin,
and each key has `kid`, base64 X.509 Ed25519 `publicKey`, `validFrom`, `validUntil`.
The release guard requires at least one currently valid key. No environment
variable or customer configuration may replace the endpoint or key authority.
Legacy `EA_EXECUTION_LICENSE_PUBLIC_KEY`/`EA_EXECUTION_LICENSE_KEY_ID` no longer
configure the production verifier; test fixtures inject test-only collaborators.

Rotate by releasing old/new public keys with an explicit overlap, switching
private issuance to the new key, renewing, then retiring the old key. The client
checks both current time and issuance time against key validity. Removing or
expiring a key denies cached tokens signed by it. EA must plan overlap around
token deadlines; key retirement can deny before an entitlement's grace ends.
There is no customer-supplied fallback, unsigned network trust update or bundled
private signing key.

Renewal is explicit. The client does not run a hidden heartbeat or report usage.
It sends only the requested lifecycle proof/account-verification data to the
release-owned endpoint, using TLS, bounded requests/responses/timeouts and no
redirects. Service polling/scheduling, if later needed, must reuse the existing
registry/scheduler with documented behavior. Offline revocation is learned on a
subsequent exchange/import, trust update or signed deadline; it is not instant.

## Product clients

The secured Event Manager registry exposes `event_manager.api.installation_*`
with REST routes `/installation/status`, `/request`, `/import`, `/lifecycle`,
`/registration/start`, `/registration/verify`, `/recovery/start`,
`/recovery/verify`, `/deactivate` beneath `/installation`. Mutations require the
existing admin/system `execution_licenses:write` authorization; status uses
`execution_credits:read`. Existing `/execution-licenses/import` also accepts
`authorizationToken` without calling the credit ledger.

Standalone recovery is available through
`java -cp <runtime-jar> com.everyarrow.installation.InstallationCli <command>`
or runner `java -jar dittoe-runner.jar --installation <command>`. Commands are
`status`, `request`, `import`, `register-start`, `register-verify`,
`recovery-start`, `recovery-verify`, `activate`, `renew`, `recover`, `transfer`,
`deactivate`. Structured inputs come from stdin, not command-line secrets.
`request` takes `{"action":"ACTIVATE"}` (or another lifecycle action); `import`
takes `{"authorizationToken":"..."}`. Local `deactivate` persists denial;
the secured lifecycle endpoint with action `DEACTIVATE` also attempts EA
notification. Manual `request`/`import` permits an EA-approved finite offline
issuance exchange; it does not grant unlimited offline use.

The product client uses the EA-private `/installation-authority/v1` protocol:
`/start`, `/verify`, `/activate`, `/renew`, `/transfer`, `/deactivate`,
`/recovery/start`, `/recovery/verify`, `/recovery/activate`. These routes are
separate from the legacy `/ea-registration` cloud platform-credential protocol.
The private implementation is owned by ea-internals#23.

Online command input supplies `accessToken` from EA's existing customer identity
provider and, for activation/transfer/recovery, an `approvalId` approved by EA.
The client moves the access token to the HTTPS Authorization header; it is not
stored with identity or included in the signed proof. Every online exchange,
including renewal, currently requires that customer credential and the existing
`installation_authority:manage` capability. There is no unattended bearer refresh
or background renewal job. Account creation/verification remains with the
existing identity provider; these clients do not send or verify a new OTP.
`start` reports approval required or readiness; `verify` checks a supplied approval.

EA approvals bind the customer, action, destination installation/key, expiry
and predecessor for replacement/recovery. Obtain identity with `status`, then
request approval through EA's existing support/operator process. An extra worker
or clone needs its own identity and approval, even for free development.
For an offline request include `approvalId` with `action`; EA must process that
proof through the private authority, then return the token for `import`.

Proofs bind approval, action, public key fingerprint, request ID, sequence and
request time. The authority accepts a five-minute request age and at most one
minute of future clock skew. The persisted pending envelope is reused on an
exact retry within this window, including after restart. Exact committed retries
return the saved response, without extending its deadlines. A stale sequence,
conflicting nonce or superseded receipt is denied. If a committed response is
lost beyond the retry window, use EA-approved recovery; do not reset sequence or
edit identity files. Recovery may reconcile an older local sequence only with
an explicit EA approval bound to that identity. It never decrements the server.

Private issuance and predecessor revocation share one PostgreSQL transaction.
A revoked predecessor learns signed revocation on its next authenticated
exchange. Whole-state offline copies remain subject to signed deadlines; this
is not perfect clone detection. No balances or credits are minted by this path.

## Validation and remaining work

Focused Java tests cover persistence, signatures, identity/key/scope mismatch,
replay, clone limitations, rotation, deadlines, revocation, recovery, transfer,
concurrent imports, corrupt state and denial before execution. Tests generate
ephemeral test keys in memory. They have been authored but not run in this task.
Installer generation and permitted static checks are recorded in #32.

Before distribution: provision approved public assets, deploy and validate the private
service and atomic predecessor revocation, run Java/registry/worker
tests, verify offline/online lifecycle and existing-install upgrade behavior,
and inspect image layers for keys or reusable entitlements. #31/#34/#35/#36 own
remaining consolidation, Console, packaging and integrated release evidence.
