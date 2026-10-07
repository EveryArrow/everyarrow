# SPDX-License-Identifier: Elastic-2.0
"""Negative package cases use disposable fixtures and require no build tools."""
import copy
import importlib.util
import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest
from zipfile import ZipFile

SCRIPT = Path(__file__).resolve().parents[1] / "check_licenses.py"
SPEC = importlib.util.spec_from_file_location("check_licenses", SCRIPT)
licenses = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = licenses
SPEC.loader.exec_module(licenses)
ROOT = SCRIPT.parent.parent


class LicenseMetadataTests(unittest.TestCase):
    def fixture(self, directory: str) -> Path:
        root = Path(directory) / "source"
        for source in [ROOT / "pom.xml", ROOT / "LICENSE", ROOT / "LICENSES.md",
                       ROOT / "scripts/LICENSE", ROOT / "scripts/NOTICE",
                       ROOT / "licenses/ELASTIC-LICENSE-2.0.txt",
                       ROOT / "event-manager/Dockerfile", ROOT / "event-manager/.dockerignore",
                       ROOT / "dittoe-schema/sdk/python/pyproject.toml",
                       ROOT / "dittoe-schema/sdk/csharp/DittoeSDK/DittoeSDK.csproj",
                       ROOT / "dittoe-schema/sdk/vbnet/DittoeSDK/DittoeSDK.vbproj",
                       *[ROOT / f"dittoe-schema/sdk/{language}/LICENSE"
                         for language in ("c", "cpp", "csharp", "python", "vbnet")]]:
            destination = root / source.relative_to(ROOT)
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(source, destination)
        for module in licenses.module_names(ROOT):
            for source in (ROOT / module).glob("*"):
                if source.name in {"pom.xml", "LICENSE", "NOTICE", "LICENSE-NOTICE.md"}:
                    destination = root / module / source.name
                    destination.parent.mkdir(parents=True, exist_ok=True)
                    shutil.copyfile(source, destination)
            if module in {"utilities", "dittoe-schema"}:
                destination = root / "licenses/historical/v0.6.0" / module / "LICENSE"
                destination.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(ROOT / "licenses/historical/v0.6.0" / module / "LICENSE", destination)
        return root

    def test_current_metadata_passes(self):
        self.assertEqual(5, len(licenses.check_source(ROOT)))

    def test_unmodified_elv2_tolerates_checkout_newlines(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            for name in ("licenses/ELASTIC-LICENSE-2.0.txt", "scripts/LICENSE"):
                path = root / name
                path.write_bytes(licenses.normalized(path.read_bytes()).replace(b"\n", b"\r\n"))
            licenses.check_source(root)
            with (root / "licenses/ELASTIC-LICENSE-2.0.txt").open("ab") as stream:
                stream.write(b"\nEveryArrow credits are required.\n")
            with self.assertRaisesRegex(ValueError, "Canonical ELv2 text changed"):
                licenses.check_source(root)

    def test_conflicting_maven_metadata_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            pom = root / "event-manager/pom.xml"
            pom.write_text(pom.read_text(encoding="utf-8").replace("<name>Business Source License 1.1</name>",
                                                 "<name>Elastic License 2.0</name>"), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "POM conflicts"):
                licenses.check_source(root)

    def test_missing_notice_resource_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            pom = root / "utilities/pom.xml"
            pom.write_text(pom.read_text(encoding="utf-8").replace("<include>NOTICE</include>", ""), encoding="utf-8")
            with self.assertRaisesRegex(ValueError, "NOTICE not packaged"):
                licenses.check_source(root)

    def test_sdk_relicensing_conflict_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            (root / "dittoe-schema/sdk/python/LICENSE").write_bytes((root / "scripts/LICENSE").read_bytes())
            with self.assertRaisesRegex(ValueError, "SDK terms conflict"):
                licenses.check_source(root)

    def test_notice_collection_keeps_transitive_originals(self):
        for old, new, error in (
                ("<excludeTransitive>false</excludeTransitive>",
                 "<excludeTransitive>true</excludeTransitive>", "transitive runtime"),
                (licenses.GENERATED_NOTICE_EXCLUSION, "**/META-INF/**", "exclude only generated"),
                (licenses.GENERATED_NOTICE_EXCLUSION, "", "exclude only generated")):
            with self.subTest(change=new), tempfile.TemporaryDirectory() as directory:
                root = self.fixture(directory)
                path = root / "dittoe-engine/pom.xml"
                source = path.read_text(encoding="utf-8")
                self.assertIn(old, source)
                path.write_text(source.replace(old, new), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, error):
                    licenses.check_source(root)

    def test_upstream_bundled_notices_survive_without_generated_recursion(self):
        prefix = "META-INF/everyarrow/dittoe-runner/"
        coordinate = prefix + "third-party/org/postgresql/postgresql/42.7.12/"
        upstream = coordinate + "META-INF/licenses/com.ongres.stringprep/stringprep-2.2/META-INF/LICENSE"
        bom = {"bomFormat": "CycloneDX", "specVersion": "1.6", "components": [
            {"name": "postgresql", "version": "42.7.12", "purl": "pkg:maven/org.postgresql/postgresql@42.7.12",
             "licenses": [{"license": {"id": "BSD-2-Clause"}}]}]}
        licenses.check_inventory(bom, [upstream], prefix)
        recursive = (prefix + "third-party/com/everyarrow/utilities/1.0/"
                     "META-INF/everyarrow/utilities/third-party/org/postgresql/postgresql/42.7.12/LICENSE")
        with self.assertRaisesRegex(ValueError, "Recursively bundled"):
            licenses.check_inventory(bom, [upstream, recursive], prefix)
        # A transitive component still needs its own coordinate entry after exclusion.
        bom["components"].append({"name": "example", "version": "1", "purl": "pkg:maven/org.example/example@1",
                                  "licenses": [{"license": {"id": "Apache-2.0"}}]})
        with self.assertRaisesRegex(ValueError, "Missing preserved dependency"):
            licenses.check_inventory(bom, [upstream], prefix)

    def test_dependency_license_and_notice_gaps_fail(self):
        prefix = "META-INF/everyarrow/event-manager/"
        bom = {"bomFormat": "CycloneDX", "specVersion": "1.6", "components": [
            {"name": "example", "version": "1", "purl": "pkg:maven/org.example/example@1",
             "licenses": [{"license": {"id": "Apache-2.0"}}]}]}
        names = [prefix + "third-party/org/example/example/1/META-INF/LICENSE"]
        licenses.check_inventory(bom, names, prefix)
        with self.assertRaisesRegex(ValueError, "Missing preserved dependency"):
            licenses.check_inventory(bom, [], prefix)
        incomplete = copy.deepcopy(bom)
        incomplete["components"][0]["licenses"] = []
        with self.assertRaisesRegex(ValueError, "Missing dependency license"):
            licenses.check_inventory(incomplete, names, prefix)
        incomplete["components"][0]["licenses"] = [{"license": {"name": "NOASSERTION"}}]
        with self.assertRaisesRegex(ValueError, "Missing dependency license"):
            licenses.check_inventory(incomplete, names, prefix)

    def test_existing_jar_with_matching_sbom_passes_and_conflicting_grant_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "schema.jar"
            prefix = "META-INF/everyarrow/dittoe-schema/"
            bom = {"bomFormat": "CycloneDX", "specVersion": "1.6", "metadata": {"component": {
                "name": "dittoe-schema", "version": "1.0.0", "licenses": [{"license": {"id": "Apache-2.0"}}]}},
                "components": []}
            def write_jar():
                with ZipFile(path, "w") as jar:
                    jar.writestr(prefix + "LICENSE", (ROOT / "dittoe-schema/LICENSE").read_bytes())
                    for name in ("LICENSES.md", "NOTICE"):
                        jar.writestr(prefix + "repository/" + name, (ROOT / name).read_bytes())
                    jar.writestr(prefix + "bom.json", json.dumps(bom))
            write_jar()
            self.assertIn("dittoe-schema/bom.json", licenses.check_jar(ROOT, "dittoe-schema", path))
            bom["metadata"]["component"]["licenses"] = [{"license": {"id": "Elastic-2.0"}}]
            write_jar()
            with self.assertRaisesRegex(ValueError, "SBOM first-party license conflicts"):
                licenses.check_jar(ROOT, "dittoe-schema", path)

    def test_jars_reject_missing_license_and_inventory(self):
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "utilities.jar"
            with ZipFile(path, "w") as jar:
                jar.writestr("META-INF/everyarrow/utilities/LICENSE", "Wrong terms")
            with self.assertRaisesRegex(ValueError, "conflicts with source"):
                licenses.check_jar(ROOT, "utilities", path)
            with ZipFile(path, "w") as jar:
                jar.writestr("META-INF/everyarrow/utilities/LICENSE", (ROOT / "utilities/LICENSE").read_bytes())
                jar.writestr("META-INF/everyarrow/utilities/NOTICE", (ROOT / "utilities/NOTICE").read_bytes())
                for name in ("LICENSES.md", "NOTICE"):
                    jar.writestr("META-INF/everyarrow/utilities/repository/" + name, (ROOT / name).read_bytes())
            with self.assertRaisesRegex(ValueError, "missing .*bom.json"):
                licenses.check_jar(ROOT, "utilities", path)

    def test_traversal_and_oversized_legal_entries_fail(self):
        for name in ("../LICENSE", "/LICENSE", "C:/LICENSE", "folder\\LICENSE"):
            with self.assertRaisesRegex(ValueError, "Unsafe archive path"):
                licenses.safe_legal_entry(name)
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "oversized.jar"
            with ZipFile(path, "w") as jar:
                jar.writestr("LICENSE", b"x" * (licenses.MAX_ENTRY_BYTES + 1))
            with ZipFile(path) as jar:
                with self.assertRaisesRegex(ValueError, "Oversized metadata"):
                    licenses.read_entry(jar, "LICENSE")

    def test_stage_preserves_terms_inventory_and_driver_sources(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name in ("LICENSE", "LICENSES.md", "NOTICE"):
                (root / name).write_text(name)
            source = root / "mariadb-sources.jar"
            source.write_bytes(b"source-evidence")
            bundle = {"utilities": {"utilities/LICENSE": b"Apache terms",
                                    "utilities/bom.json": b'{"bomFormat":"CycloneDX"}'}}
            destination = root / "package"
            licenses.stage_bundle(root, destination, bundle, [source])
            self.assertEqual(b"source-evidence", (destination / "drivers/mariadb-sources.jar").read_bytes())
            inventory = json.loads((destination / "bundle-inventory.json").read_text())
            self.assertIn("artifacts/utilities/utilities/LICENSE", inventory["sha256"])
            self.assertEqual("required-before-distribution", inventory["legalApproval"])
            with self.assertRaisesRegex(ValueError, "already exists"):
                licenses.stage_bundle(root, destination, bundle, [source])


if __name__ == "__main__":
    unittest.main()
