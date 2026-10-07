# Licensing implementation and distribution review

Owner: [#1](https://github.com/EveryArrow/everyarrow/issues/1).
Checkpoint: 2026-10-03. This is engineering evidence, not legal approval.

## Current grants and eligibility

The approved destination license is unmodified Elastic License 2.0 for eligible
EveryArrow product material. Root, Event Manager and DITTOE Engine currently
retain BUSL-1.1 because the rights paperwork is unfinished. Newly authored
packaging tooling under `scripts/` has an explicit ELv2 boundary. Utilities,
DITTOE Schema and all schema SDKs retain Apache-2.0. Upstream licenses and notices
always remain applicable to their own material.

The root NOTICE declares an exclusive Wildthought LLC grant to EveryArrow LLC.
Andy confirmed ownership of both companies and that the paperwork needs to be
finished. Neither common ownership nor a Git author proves assignment or the
scope of the grant. The signed agreement and contribution assignments were not
available for inspection. Distribution under a new grant remains blocked.

The public history is a three-commit source snapshot, authored under the
EveryArrow account. That snapshot is insufficient contribution provenance.
The originating core history contains multiple team contributors. Existing
headers include `EveryArrow, Inc.` while the licensor notice names EveryArrow
LLC and Wildthought LLC. Preserve the notices until counsel confirms the proper
entity and chain of rights; do not silently rename copyright holders.

| Component | Evidence and unresolved work |
| --- | --- |
| Root, Event Manager, DITTOE Engine | Existing BSL grant and exclusive-grant declaration; underlying scope and contribution assignments unverified. ELv2 transition deferred. |
| Utilities, DITTOE Schema and SDKs | Existing Apache text/POMs preserved. No product relicensing; contribution and upstream attribution evidence still required for release. |
| Console | Relocated locally to `console/`; inspected package.json has no license field. Directory rights checkpoint prevents a new grant. Contribution/asset/font provenance and npm inventory need review before distribution or an ELv2 declaration. |
| Selected plugins and DITTOE Runner | Relocated locally. Six plugin POMs and the single Runner POM now preserve their actual rights files, namespaced SBOMs and dependency notices. Directory rights checkpoints and the Runner's original All Rights Reserved text preserve the unresolved boundary. First-party grants, built JARs, dependency shading and driver/source closure still need review. |
| Installer, SQL, Docker and release tooling | Draft source and reviewed platform seed/upgrade/finance inputs are now in this checkout. Directory rights checkpoints preserve the original unestablished grants. Live database validation, sample-data provenance, container bases and redistribution obligations remain unresolved under #31/#35. |
| Newly authored scripts in this task | Explicit ELv2 text and notice; no reuse of proprietary sibling implementations. This boundary grants no rights to unresolved existing components. |

The existing consolidation inventory remains the source-path inventory; this
table records review status and creates no alternate product catalog.

## Source rights and execution entitlements

ELv2 defines source/software rights and its own restrictions, including protection
of license-key functionality. It does not define credit units, prices, required
reporting, installation identity, renewal policy or customer-specific commercial
rights. Separate reviewed product and commercial documents must define those
matters. No payment or reporting clause is inserted into ELv2.

Approved product direction: every installation requires explicit authorization,
including free development; creation/configuration is free; defined product
usage consumes credits in every environment; Perch monitoring development is
product usage. These are product requirements for #32/#33, not a summary of
rights under the current BSL or Apache grants and not proof of implementation.
Purchased execution entitlements must refer to those approved runtime contracts.

Local machine binding and accounting on a customer-controlled host can be
modified or bypassed. No unbypassable enforcement, hidden telemetry or destructive
remote control is promised or introduced by this work.

## Packaging interfaces

Core Maven resource settings carry the module's actual license at
`META-INF/everyarrow/<module>/LICENSE`, with its notice where present. Legacy
paths remain for existing consumers. The module-specific paths prevent Apache
and product license collisions when shading dependencies.

At `prepare-package`, CycloneDX 2.9.1 is configured to produce a per-module JSON SBOM in the same
directory. Dependency-plugin 3.8.1 preserves runtime/compile dependency license,
notice, copyright, authors and copying files under coordinate-separated
`third-party/` directories. Original bytes and filenames are preserved. Test,
provided and system dependencies are outside this distribution inventory; the
SBOM is a dependency inventory, not proof every listed component is embedded.
These settings have not been validated in built artifacts in this task.

The six selected plugins and canonical Runner use the same existing lifecycle
pattern at `META-INF/everyarrow/<artifactId>/`. Plugins read the shared
`plugins/LICENSE` rights checkpoint; Runner reads its original All Rights
Reserved text. Their POMs declare no new first-party grant. The generated Docker
builder carries the shared plugin rights input, and plugin fingerprints include
it. This prevents source relocation or resource filtering from silently
relicensing customer components.

License text in an SBOM alone does not establish ownership or discharge source,
relinking or attribution obligations. Dependencies without sufficient terms and
notice evidence must be resolved before distribution. Existing MariaDB binary,
matching source archive, replaceability and driver notice remain a separate
package. The source archive may not be a complete corresponding-source package;
counsel and artifact review must confirm the upstream source/build requirements.

Each schema SDK now carries a copy of the canonical schema Apache text. Static
checks reject divergent copies. Python's existing setuptools metadata references
that license file, and C#/VB NuGet metadata states Apache-2.0 and packs the text.
SDK builds/packages have not been run; C/C++ binary packaging has no new build
path in this task. Future packaging must carry the same text and notices.

`scripts/check_licenses.py` performs core source checks without building.
`--customer-source` additionally checks selected plugin/Runner legal-resource
configuration. `--artifacts` inspects existing core JARs and the driver package.
`--customer-artifacts` implies both checks and also inspects existing selected
plugin/Runner JARs. Customer selection comes from the existing surface and the
single Runner source, rather than another catalog. The checker verifies current
rights files, artifact identity, dependency terms/notices and included core
license boundaries; it rejects separately packaged driver classes embedded in
customer JARs. A rights checkpoint passing inspection grants no rights.

`--stage <new-directory>` copies inspected JAR legal resources and core drivers
into a portable bundle without invoking a build. The bundle inventory identifies
whether it contains core only or core plus customer JAR legal resources. Console,
image layers, base images, installer and AMI packages require separate review.
The staged Docker controller remains the build owner and has not yet been wired
to consume this full inspector bundle. The existing Runner artifact builder now
exports its own driver and current root/component legal resources; schema-2
inventory, Docker, release-archive and AMI source consumers carry/check those
files. See [the Runner package contract](runner-package.md). Installer,
Event Manager/plugin propagation, shade/Class-Path closure and exact built
evidence remain unfinished. Do not create a second release controller.

The existing core Docker example copies accessible legal resources to
`/licenses/everyarrow/`. Its OCI license field describes the current first-party
grant; bundled dependencies and the base image retain separate upstream terms.
This example does not prove the full customer image, installer, runner or
release archive contains this evidence.

## Required distribution evidence and handoff

1. Finish and privately review entity grants, contribution assignments and
   relicensing authority. Resolve imported code/assets/datasets independently.
2. Once rights are established, replace root, Event Manager and DITTOE Engine
   LICENSE files with the exact pinned ELv2 text; update their POMs, headers,
   notices, current docs and existing BSL-specific tests together. Preserve
   historical terms and Apache/upstream boundaries. Do not apply a blanket
   replacement to third-party notices.
3. Under #31/#35, finish validation of the relocated Console/plugin/runner/installer inputs.
   Align package.json and lockfile root metadata with their actual grants; retain
   dependency license metadata. Include npm and container/dataset inventories.
4. Extend the existing staged Docker/archive process to carry the legal bundle,
   each plugin/runner/Console inventory and full driver/source package. Review
   each image and supported runner target, including base-image notices and
   any source-offer obligations. Do not label incomplete images compliant.
5. Obtain legal review of the exact source/distribution and separate commercial
   documents; preserve the review reference privately. Perform authorized builds
   and inspect their exact artifacts under #36 before distribution.

Permitted static validation:

Dependency notice collection uses the resolved transitive runtime dependencies
and the existing coordinate-based directories. Each module keeps its own
LICENSE/NOTICE and SBOM. Maven excludes only generated
`**/META-INF/everyarrow/*/third-party/**` trees when extracting notices from
dependencies, preventing Utilities -> Engine -> Runner from nesting the same
generated bundles repeatedly. Original upstream notices, including notices for
libraries embedded inside an upstream JAR, retain their original paths and bytes.
Each independently distributed module still collects its runtime dependency
closure. The verifier rejects recursive generated bundles, missing transitive
notice coverage, and broader exclusions that could discard original terms.

This changes Maven packaging inputs and requires a fresh affected build once.
Existing built JARs and extracted resources are not edited; the maintained Docker
build already invokes Maven clean before packaging. BuildKit can reuse unchanged
layers on subsequent retries. Source checks do not establish actual JAR coverage;
the existing artifact checks below remain required after the build.

Use Python 3.11 or newer for the packaging checks.

```powershell
python scripts/check_licenses.py --customer-source
python -m unittest discover -s scripts/tests -p 'test_*.py'
git diff --check
```

Remaining commands for Andy, from this checkout, when he chooses to build:

```powershell
.\mvnw.cmd --batch-mode --no-transfer-progress clean verify
python scripts/check_licenses.py --artifacts
python scripts/check_licenses.py --artifacts --stage target/legal-core-bundle
```

After Andy builds the selected plugins and Runner through the existing customer
build flow, inspect their existing JARs in the same product checkout:

```powershell
python scripts/check_licenses.py --customer-artifacts --stage target/legal-customer-jar-bundle
```

This command fails if any required core or selected customer JAR/driver input is
missing. It has not been run against real built customer artifacts. Synthetic
archive regression tests verify inspector behavior, not distribution compliance.

When Andy authorizes SDK package validation, use the existing package tools:

```powershell
python -m build dittoe-schema/sdk/python
dotnet pack dittoe-schema/sdk/csharp/DittoeSDK/DittoeSDK.csproj -o target/sdk-packages/csharp
dotnet pack dittoe-schema/sdk/vbnet/DittoeSDK/DittoeSDK.vbproj -o target/sdk-packages/vbnet
```

These SDK commands have not been run. Inspect the resulting wheels/source and
NuGet archives for Apache terms and package metadata before distribution.

Use a fresh stage directory; the tool will not overwrite an existing package.
These commands do not resolve missing rights or approve distribution. npm and
full Docker commands must use the existing build owner after #31/#35 migration,
with frozen source revisions and the final release version; no release version
or completed customer input closure is invented here.
