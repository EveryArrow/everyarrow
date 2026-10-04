# EveryArrow customer build runbook

`ea-build.ps1` is the canonical source-build entrypoint. It builds the customer
Docker release, either on the local Docker host (`DOCKER`) or an EC2 Docker host
(`EC2`), with one explicit runner target:

```powershell
.\scripts\build\ea-build.ps1 -Build DOCKER -Runner DOCKER
.\scripts\build\ea-build.ps1 -Build DOCKER -Runner EC2
.\scripts\build\ea-build.ps1 -Build EC2 -Runner DOCKER
.\scripts\build\ea-build.ps1 -Build EC2 -Runner EC2
```

These are operator build commands, not checks. They require reviewed source,
configured target resources and explicit authorization to execute. Current
product rights, authority/sample-data assets and exact-artifact/runtime evidence
remain unfinished. See [the product guide](../../docs/product-guide.md).

`ea-invoke.ps1` operates a previously built combination with `-Invoke DOCKER` or
`-Invoke EC2` and `-Runner DOCKER` or `-Runner EC2`. The default action is `Start`;
`Stop`, `Status` and `Ready` use the existing release lifecycle. Image activation
uses `--no-build`. The build entrypoint accepts only explicit `DOCKER`/`EC2`
build and runner targets. Native development startup stays in private tooling.

## Source and machine-local settings

Copy `ea-build.env.example` to the machine-local path reported by the entrypoint,
normally `%LOCALAPPDATA%\EveryArrow\ea-build.env`. It is literal `NAME=VALUE`
data, never executable shell. `NOT_AVAILABLE` means an unset machine setting;
only the selected target's requirements are consumed. AWS credentials remain
in the selected AWS CLI profile/normal chain, not in this file.

`EA_BUILD_PRODUCT_ROOT` selects the canonical `EveryArrow/everyarrow` checkout;
otherwise the script's repository root is used. Replace historical split-source
root settings with this optional field; no sibling repository path is needed.
The default surface is `everyarrow-public`.
Console, plugin and worker contexts derive from one committed product snapshot.
`-AllowDirty` does not package local edits. Recreate historical split-source
plans rather than using them for a canonical build.

Review the intended changes before building. `scripts/ea-commit.ps1` is a small
wrapper around ordinary Git: it shows status, stages all pending changes, shows
the staged summary and commits using the required `-Message`. Its default target
is this product checkout, independent of the caller's current directory:

```powershell
& 'C:\Users\andy\Documents\GitHub\Dev\everyarrow\scripts\ea-commit.ps1' -Message 'Update product source'
& 'C:\Users\andy\Documents\GitHub\Dev\everyarrow\scripts\ea-commit.ps1' --internal -Message 'Update product and internal tooling'
```

`-Internal`/`--internal` also commits the private sibling checkout, with the same
message, after the product commit. Both repositories are checked before staging;
clean repositories are skipped. Normal Git hooks remain enabled. Git output
pagers are disabled so the staged summary cannot pause the wrapper. A private-commit
failure leaves any successful product commit in place and is reported. The
wrapper does not push or build. Its private checkout resolver accepts the current
`everyarrow-ui` name or the intended `everyarrow-internal` name, rejecting missing
or ambiguous checkouts. Historical multi-repository helpers remain retired.
Private EA source has its own history and is not a customer Docker build input.

The direct customer build command from Andy's workspace is:

```powershell
& 'C:\Users\andy\Documents\GitHub\Dev\everyarrow\scripts\build\ea-build.ps1' -Build DOCKER -Runner DOCKER
```

The private repository's build entrypoint delegates to this controller. Historical
donor entrypoints are not the current source-build owner. Product source assets and
their fingerprints use the selected `EA_BUILD_PRODUCT_ROOT`; controller-command
fingerprints identify the invoking script checkout. Build results remain unverified
until Andy runs the required checks. The empty authority trust bundle still blocks
a customer release; provide approved assets rather than bypassing that check.

## Existing release flow

The stage controller owns source selection, installer metadata, the single
Runner artifact, images, database upgrades, activation/readiness, archive and
retention. It invokes `Invoke-EveryArrowDockerRepackage.ps1`,
`Build-EveryArrowDittoeRunnerArtifact.ps1`, `Invoke-EveryArrowDockerImageBuild.ps1`
and the existing lifecycle/database commands. EC2 runner publication consumes
that same verified artifact through `Publish-EveryArrowDittoeRunnerAmi.ps1`.
Host placement does not create a second implementation. No archive, readiness
or lifecycle command should silently rebuild an image.

The selected [surface](../../builds/event-manager-surfaces/everyarrow-public.json)
owns plugin composition. Registry resources are source; target JARs, installer
projects, staged plugins and release archives are generated artifacts.
[Database packaging](../../docs/customer-database-packaging.md) documents the
fresh/upgrade inputs and historical checksum contract. Plugin build stages
consume the existing shared `plugins/LICENSE`; legal-boundary edits invalidate
their stage fingerprints. Maven metadata preservation is not artifact approval.

## Validation and release truth

Read-only/source checks can run without Maven/npm/Docker builds:

```powershell
python scripts/check_licenses.py --customer-source
python -m unittest discover -s scripts/tests -p 'test_*licenses.py'
.\scripts\test\product-source-contract.issue-31.tests.ps1
.\scripts\test\customer-database-package.issue-35.tests.ps1
.\scripts\test\event-manager-logging.issue-38.tests.ps1
```

The logging fixture checks Event Manager's approximately 20 GiB retained Docker
console-log budget across base and release generators, with and without Docker
Runner. Its runtime default-level test is `LoggingConfigurationTest` in Maven;
the installer source contract is in `default-install-options.test.mjs`. These
tests do not replace rebuilt-image and recreated-container validation.

Java/Console builds, SQL integration and Docker/layer checks require their own
authorized runs. The current default installer suite still fails its required
AdventureWorks artifact check. Driver/source/notices must still reach every
customer image and worker consumer. Missing production trust or legal evidence
blocks distribution. A successful source check, written code or closed issue
does not establish a release; verify the exact published version only after
publication is authorized.

After authorized builds, `python scripts/check_licenses.py --customer-artifacts`
inspects existing core, selected plugin and Runner JARs plus the core driver
package. Add `--stage <new-directory>` to export their inspected legal resources.
This does not inspect Console assets, image layers or installer/AMI packages;
the current Docker controller still needs full legal/driver-bundle propagation.

The [Runner package contract](../../docs/runner-package.md) now inventories
driver/source/notice and accessible legal files in its existing artifact flow.
Docker, release archive and AMI source consumers retain that full inventory.
Run `.\scripts\test\runner-package.issue-35.tests.ps1` for disposable integrity
fixtures. Installer/Event Manager propagation, shade/Class-Path closure and
actual image/AMI/runtime validation remain unfinished.
