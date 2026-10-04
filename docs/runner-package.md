# Canonical DITTOE Runner package

The existing artifact builder and validator under `scripts/build/` own this
package. Docker, AMI publication and release archives consume the same Runner
source and payload. This is a local source checkpoint: no consolidated artifact,
image, AMI or release has been built or published in this work.

## Payload and integrity

Artifact manifest schema 2 keeps `dittoe-runner.jar`, its Main-Class and Java 21
runtime contract. It adds every payload file's relative path, SHA-256 and size,
plus a digest over the sorted inventory. The JAR digest remains separate from
the payload digest. Changing driver, source or legal bytes changes package
identity even when the main JAR stays unchanged.

```text
dittoe-runner.jar
dittoe-runner.jar.sha256
dittoe-runner.manifest.json
dittoe-runner.package.sha256
drivers/
  mariadb-java-client-<engine-version>.jar
  mariadb-java-client-<engine-version>-sources.jar
  MARIADB-CONNECTOR-J-NOTICE.txt
licenses/
  LICENSE
  NOTICE
  LICENSES.md
  everyarrow/
    installation-authorization/
    utilities/
    dittoe-schema/
    dittoe-engine/
    dittoe-runner/
```

Each component's legal directory includes its current LICENSE, generated
dependency inventory and preserved upstream notices. Driver version and notice
originate in the existing Engine Maven package. No new first-party license is
declared by copying these resources. Root/core BSL, Apache boundaries, explicit
installation-client terms and Runner's original rights remain applicable.

The validator requires the complete file set, paired driver/source filenames,
filtered notice, per-component LICENSE/inventory, matching sizes/hashes and
complete checksum text. It rejects modified/missing/extra files, unknown
component files, link/reparse-point inputs, inventory path changes, duplicate
inventory entries and old schema-1 packages. Canonical customer packages must
be regenerated; historical packages are not silently certified as complete.

`dittoe-runner.package.sha256` covers payload files using paths relative to the
package directory. The manifest and checksum controls are outside that digest
to avoid self-reference. Hashes verify bytes against a trusted release manifest;
they do not sign a release, establish ownership or authorize a machine.

## Existing consumers

- The artifact Dockerfile exports Engine drivers and namespaced component/root
  legal resources from the same committed product snapshot.
- The Runner Docker image copies the verified inventory and checks all payload
  checksums during image construction. Resources remain under its Runner work
  directory, including `drivers/` and `licenses/`.
- AMI publication constructs uploads and downloads from that same inventory,
  including its control files. S3 prefix, AMI name and reuse filter use the
  complete payload digest. The generated service checks payload checksums before
  startup. No AWS operation was executed to validate this source change.
- The release exporter copies nested inventory files, then validates the copied
  package before archiving. A fixture executes that bounded copy section without
  Docker or release commands.

Root legal-file changes invalidate the existing Runner source/package stage
fingerprints. Builder and validator result records include payload digest, file
count and checksum path. There is no second Runner or release controller.

## Validation and remaining closure

Source/integrity fixture checks, without builds or dependency execution:

```powershell
.\scripts\test\runner-package.issue-35.tests.ps1
python scripts/check_licenses.py --customer-source
python -m unittest discover -s scripts/tests -p 'test_*licenses.py'
```

The fixtures test inventory integrity and real copy/list construction. Their
dummy driver bytes and minimal inventories are not actual upstream packages and
do not establish distribution compliance.

Still required under #35/#36: installer download/validation/mounting of the full
package, Event Manager/plugin driver propagation, Runner/plugin shade exclusions
and effective runtime Class-Path, release-proof consumers that compare package
identity, exact built artifacts and all supported runtime tests. Driver classes
have not been removed from current shaded consumers in this slice. The package
source/source-offer sufficiency, rights, container bases and production authority
assets also remain release requirements. See [licensing review](licensing-review.md)
and [the product guide](product-guide.md).
