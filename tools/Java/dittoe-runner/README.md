# DITTOE Runner

This directory is the standalone DITTOE Runner source used by Docker local mode
and the AMI builder. The dittoe-runner directory, JAR, release tag, and Java
entrypoint use the DITTOE name. The configuration filename is `dittoe-runner.json`.

## Source Of Truth

- Authoritative source: `EveryArrow/everyarrow/tools/Java/dittoe-runner`.
- Docker and supported provider packaging consume this same artifact. Historical
  sibling checkouts are cutover evidence, not a second implementation.
- See [the product guide](../../../docs/product-guide.md) and
  [installation authorization](../../../docs/installation-authorization.md).

## Build

From this directory:

```sh
mvn -DskipTests package
```

The shaded artifact is written to `target/dittoe-runner.jar`.

## Config

The runner expects a `dittoe-runner.json` file next to the jar at runtime.

Execution and shutdown behavior use separate limits:

- `pipelineExecutionDeadlineSeconds` (default `3600`): maximum wall-clock time
  for one pipeline attempt before it is recorded as `TIMED_OUT`.

- `shutdownGraceSeconds` (default `300`): time allowed for claimed or running
  work to reach a recorded terminal state after draining begins.
- `shutdownTerminationWaitSeconds` (default `15`): time allowed for a timed-out
  owned process tree to exit after graceful termination is requested.
- `processForcedTerminationWaitSeconds` (default `15`): time allowed to confirm
  the owned process tree exited after forced termination.
- `processStreamJoinWaitSeconds` (default `5`): bounded join time for child
  stdout and stderr readers.
- `diagnosticTailCharacters` (default `32768`): maximum child stderr retained
  for terminal reporting; the complete stream continues through Log4j.
- `runnerArtifactRetentionDays` (default `7`) and
  `runnerArtifactRetentionCount` (default `20`): bounds for completed error CSVs
  in the runner working directory. Active CSVs and recovery evidence are excluded.

Timeout cleanup snapshots descendants from the exact process launched for the
attempt. It does not search for or terminate processes by name. A timed-out
attempt is never replayed automatically. If cleanup cannot be confirmed, the
runner stops accepting work and a short-lived host is not retired automatically.

The runner writes the latest lifecycle snapshot to
`<runnerWorkingDirectory>/dittoe-runner-lifecycle.json`. The file records accepting,
claiming, running, draining, completed, failed, timed-out, and terminated states,
including the active work identifier and any cleanup failure.
The same journal records broker connectivity. The read-only `--healthcheck`
command classifies the runner as alive, ready, busy, draining, disconnected, or
unavailable without initializing a provider or queue consumer. Busy and
disconnected are live results, so pipeline duration and broker interruption do
not create health-triggered restart loops.

`instance.suspend`, short-lived runner completion, and JVM shutdown signals all
use the same idempotent drain coordinator. Draining closes the queue consumer
first while leaving status producers available for active work. LOCAL runners
exit their process after cleanup; hosted runners issue host shutdown only after
the drain completes.

Provider identity/storage and retirement remain separate contracts. Docker
commands must declare `instanceProvider=DOCKER` and `shortLived=false`; after a
durably handled terminal outcome and confirmed cleanup, the worker returns to
the existing pool. EC2 commands must declare `instanceProvider=EC2` and
`shortLived=true`; after the same common lifecycle completes, the retirement
policy invokes the existing OS shutdown path for the explicitly owned host.
Provider/lifetime mismatches and Azure or GCP runtime selection fail explicitly.

## Note

Pipeline child processes resolve this runner's canonical artifact through
`RunPipelineHandler`; no separate maintained worker implementation is required.
Driver/source/notice propagation and exact Docker/AMI artifact validation remain
unfinished distribution work. The original LICENSE remains effective; source
relocation does not establish redistribution permission.
