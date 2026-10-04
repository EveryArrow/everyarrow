# Prompt 6 accounting checkpoint — 2026-10-03

Owning issues: EveryArrow/everyarrow#33 and EveryArrow/ea-internals#140.
This is an implementation checkpoint, not completion or release evidence.
Andy requested that we finish the current bounded work and stop for discussion.

## Changes in this checkpoint

- Canonical `ServiceCallDefinition.annotations.call.usagePurpose` owns operation,
  authoring, control and delegated-execution classification. The existing callable
  annotation and JSON registry paths populate it; the execution pipeline binds it
  before hooks. Missing purpose defaults to metered operation.
- Removed credit exemptions inferred from service-name substrings. Internal
  lifecycle exemptions require authenticated internal context and typed flags.
  Free authoring remains subject to installation admission.
- Classified 176 checked-in Console/Foundry definitions, the Console registration
  helpers and four Swarm dispatch/control entrypoints. Generated customer-data
  API definitions retain the operation default. This does not finish Perch usage
  classification or every nested execution path.
- Nested ServiceCalls no longer inherit a parent's credit reservation or settlement
  metadata. They resolve their own registry purpose.
- Rates use successfully written target rows; reads alone and zero writes cost
  zero in the row policy. Integer arithmetic handles large counts without overflow.
  Event Manager operation rates are independent of transport. Its existing defaults
  are preserved; `EA_EXECUTION_ROWS_PER_CREDIT` and
  `EA_EXECUTION_OPERATION_CREDITS` accept positive integers. These are configurable
  policy defaults, not approved commercial prices.
- Eight JDBC strategies now report actual affected-row/COPY counts after each data
  transaction commits. Earlier commits remain observable after a later failure;
  PostgreSQL DO NOTHING conflicts do not count as written rows. The insertion
  observer serializes concurrent updates and rejects negative counts.

## Evidence and limits

Source checks passed: seven JSON resources parsed, all 176 edited definitions had
explicit purposes, name-substring exemptions were absent, ten transaction
notifications followed commits, and `git diff --check` found no whitespace errors.

Added or updated focused Java tests for policy rates, zero writes, large counts,
registry purpose, exemption abuse, concurrent row counting, skipped conflicts,
and failed commits after earlier completed batches. Java tests, compilation and
runtime integration were **not run**; Andy retains build execution.

The unfinished machine-request extension was removed from this checkpoint. No
private wallet implementation, additional deployment tier or release flow was
introduced. Existing default allowing mode and installed/deployed software were
not changed.

## Work still required to complete Prompt 6

1. Wire actual DITTOE domain usage into credit admission, budget growth and durable
   settlement, including direct execution and Runner paths. Policy/counting changes
   alone do not gate pipeline writes or charge completed rows.
2. Persist stable logical-work receipts to prevent retry and nesting double charges;
   handle interrupted or failed settlement without losing known committed usage.
3. Implement the private shared customer wallet and bounded signed machine
   allowances using the approved installation/issuer boundaries. Reports remain
   machine claims; they are not independent proof of customer-held target commits.
4. Finish Perch monitoring classification and focused accounting, concurrency,
   identity isolation and recovery validation. Leave both owning issues open.

Prompt 5 follows Prompt 6. Consolidation and full release validation require the
separately agreed release plan.

## Focused validation commands for Andy

Run from the canonical `everyarrow` checkout, using Java 21:

```powershell
mvn -pl dittoe-engine -am "-Dtest=PipelineExecutionCreditPolicyTest,DataInsertionObserverTest,InsertDoNothingOnConflictStrategyTest" -Dsurefire.failIfNoSpecifiedTests=false test
mvn -pl event-manager -am "-Dtest=DefaultExecutionCreditPolicyTest,ExecutionCreditHookTest,ExecutionCreditGateFactoryTest,UsagePurposeContractTest,ExecutionCreditPipelineTest" -Dsurefire.failIfNoSpecifiedTests=false test
```

These commands provide focused evidence only; they do not replace the later
integrated Docker release gate.
