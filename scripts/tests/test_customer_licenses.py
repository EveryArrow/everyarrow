# SPDX-License-Identifier: Elastic-2.0
"""Customer legal packaging input regressions; no Maven or dependency execution."""
import importlib.util
import json
from pathlib import Path
import shutil
import sys
import tempfile
import unittest
import warnings
from zipfile import ZipFile

SCRIPT = Path(__file__).resolve().parents[1] / "check_licenses.py"
SPEC = importlib.util.spec_from_file_location("customer_check_licenses", SCRIPT)
licenses = importlib.util.module_from_spec(SPEC)
sys.modules[SPEC.name] = licenses
SPEC.loader.exec_module(licenses)
ROOT = SCRIPT.parent.parent


class CustomerLicenseMetadataTests(unittest.TestCase):
    def fixture(self, directory):
        root = Path(directory)
        relative_files = ["builds/event-manager-surfaces/everyarrow-public.json", "plugins/LICENSE",
                          "tools/Java/dittoe-runner/LICENSE"]
        relative_files += [source + "/pom.xml" for source in licenses.check_customer_source(ROOT)]
        for relative in relative_files:
            destination = root / relative
            destination.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(ROOT / relative, destination)
        return root

    def change_pom(self, root, old, new):
        path = root / "plugins/perch/pom.xml"
        source = path.read_text(encoding="utf-8")
        self.assertIn(old, source)
        path.write_text(source.replace(old, new), encoding="utf-8")

    def test_current_customer_sources_pass(self):
        self.assertEqual(7, len(licenses.check_customer_source(ROOT)))

    def test_filtered_or_replaced_rights_source_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            self.change_pom(root, "<directory>${project.basedir}/..</directory>",
                            "<directory>${project.basedir}/../../scripts</directory>")
            with self.assertRaisesRegex(ValueError, "existing unfiltered rights boundary"):
                licenses.check_customer_source(root)

    def test_removed_license_input_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            (root / "plugins/LICENSE").unlink()
            with self.assertRaisesRegex(ValueError, "rights boundary missing"):
                licenses.check_customer_source(root)

    def test_colliding_component_path_fails(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            self.change_pom(root, "META-INF/everyarrow/perch-plugin", "META-INF/everyarrow/security-plugin")
            with self.assertRaisesRegex(ValueError, "existing unfiltered rights boundary"):
                licenses.check_customer_source(root)

    def test_late_inventory_and_colliding_notices_fail(self):
        for old, new, error in [
                ("<phase>prepare-package</phase>", "<phase>package</phase>", "before JAR/shade"),
                ("<useRepositoryLayout>true</useRepositoryLayout>", "<useRepositoryLayout>false</useRepositoryLayout>", "notices may be omitted or collide"),
                ("<includeProvidedScope>false</includeProvidedScope>", "<includeProvidedScope>true</includeProvidedScope>", "non-distributed provided")]:
            with self.subTest(case=old), tempfile.TemporaryDirectory() as directory:
                root = self.fixture(directory)
                self.change_pom(root, old, new)
                with self.assertRaisesRegex(ValueError, error):
                    licenses.check_customer_source(root)

    def test_selected_private_and_duplicate_sources_fail(self):
        for invalid_source, expected in [("../ea-internals/plugins/marketing", "Unsafe customer plugin source"),
                                          ("plugins/security", "Duplicate customer plugin source")]:
            with self.subTest(source=invalid_source), tempfile.TemporaryDirectory() as directory:
                root = self.fixture(directory)
                path = root / "builds/event-manager-surfaces/everyarrow-public.json"
                surface = json.loads(path.read_text())
                surface["plugins"][1]["source"] = invalid_source
                path.write_text(json.dumps(surface), encoding="utf-8")
                with self.assertRaisesRegex(ValueError, expected):
                    licenses.check_customer_source(root)

    def test_recursive_or_overbroad_notice_collection_fails(self):
        for old, new, error in (
                (licenses.GENERATED_NOTICE_EXCLUSION, "", "exclude only generated"),
                (licenses.GENERATED_NOTICE_EXCLUSION, "**/META-INF/**", "exclude only generated"),
                ("<excludeTransitive>false</excludeTransitive>",
                 "<excludeTransitive>true</excludeTransitive>", "transitive runtime")):
            with self.subTest(change=new), tempfile.TemporaryDirectory() as directory:
                root = self.fixture(directory)
                self.change_pom(root, old, new)
                with self.assertRaisesRegex(ValueError, error):
                    licenses.check_customer_source(root)


class CustomerJarTests(unittest.TestCase):
    def fixture(self, directory):
        root = CustomerLicenseMetadataTests().fixture(directory)
        for relative in ["pom.xml", "LICENSE", "LICENSES.md", "NOTICE"]:
            shutil.copyfile(ROOT / relative, root / relative)
        for module in licenses.module_names(ROOT):
            for name in ("pom.xml", "LICENSE"):
                destination = root / module / name
                destination.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(ROOT / module / name, destination)
        return root

    def entries(self, root, source):
        pom = licenses.ET.parse(root / source / "pom.xml").getroot()
        artifact_id = licenses.pom_text(pom, "m:artifactId")
        prefix = f"META-INF/everyarrow/{artifact_id}/"
        rights = root / source if source == "tools/Java/dittoe-runner" else root / "plugins"
        bom = {"bomFormat": "CycloneDX", "specVersion": "1.6", "metadata": {"component": {
            "name": artifact_id, "version": licenses.pom_text(pom, "m:version")}}, "components": [
                {"group": "org.example", "name": "dependency", "version": "1",
                 "purl": "pkg:maven/org.example/dependency@1",
                 "licenses": [{"license": {"id": "Apache-2.0"}}]}]}
        entries = {prefix + "LICENSE": (rights / "LICENSE").read_bytes(),
                   prefix + "bom.json": json.dumps(bom).encode(),
                   prefix + "third-party/org/example/dependency/1/LICENSE": b"original dependency terms"}
        for module in licenses.module_names(root):
            entries[f"META-INF/everyarrow/{module}/LICENSE"] = (root / module / "LICENSE").read_bytes()
        return entries, prefix

    def write_jar(self, root, source, entries):
        filename = "dittoe-runner.jar" if source == "tools/Java/dittoe-runner" else "customer.jar"
        path = root / source / "target" / filename
        path.parent.mkdir(parents=True, exist_ok=True)
        with ZipFile(path, "w") as jar:
            for name, data in entries.items():
                jar.writestr(name, data)
        return path

    def test_seven_existing_customer_jars_and_staging(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            sources = licenses.check_customer_source(root)
            for source in sources:
                entries, _ = self.entries(root, source)
                self.write_jar(root, source, entries)
            # Match the existing Runner shade/export contract even when Maven
            # leaves a versioned, unshaded artifact beside the selected JAR.
            unshaded = root / "tools/Java/dittoe-runner/target/dittoe-runner-1.0.jar"
            unshaded.write_bytes(b"not the release artifact")
            bundles = licenses.inspect_customer_artifacts(root, sources)
            self.assertEqual(set(sources), set(bundles))
            destination = root / "legal-package"
            licenses.stage_bundle(root, destination, bundles, [], customer_artifacts=True)
            inventory = json.loads((destination / "bundle-inventory.json").read_text())
            self.assertEqual("existing-core-and-customer-jars", inventory["scope"])
            self.assertEqual("required-before-distribution", inventory["legalApproval"])
            worker_license = "artifacts/tools/Java/dittoe-runner/dittoe-runner/LICENSE"
            self.assertEqual((root / "tools/Java/dittoe-runner/LICENSE").read_bytes(),
                             (destination / worker_license).read_bytes())
            self.assertEqual(licenses.hashlib.sha256((destination / worker_license).read_bytes()).hexdigest(),
                             inventory["sha256"][worker_license])
            (unshaded.parent / "dittoe-runner.jar").unlink()
            with self.assertRaisesRegex(ValueError, "Missing canonical Runner JAR"):
                licenses.inspect_customer_artifacts(root, sources)

    def test_missing_or_conflicting_customer_terms(self):
        for value in (None, b"A fabricated ELv2 grant"):
            with self.subTest(value=value), tempfile.TemporaryDirectory() as directory:
                root = self.fixture(directory)
                source = "plugins/perch"
                entries, prefix = self.entries(root, source)
                if value is None:
                    del entries[prefix + "LICENSE"]
                else:
                    entries[prefix + "LICENSE"] = value
                path = self.write_jar(root, source, entries)
                with self.assertRaisesRegex(ValueError, "missing .*LICENSE|current rights boundary"):
                    licenses.check_customer_jar(root, source, path)

    def test_invalid_inventory_wrong_identity_and_invented_grant(self):
        cases = [([], "invalid customer inventory"),
                 ({"metadata": []}, "invalid customer inventory metadata")]
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            source = "plugins/perch"
            entries, prefix = self.entries(root, source)
            bom = json.loads(entries[prefix + "bom.json"])
            wrong = json.loads(json.dumps(bom))
            wrong["metadata"]["component"]["name"] = "another-product"
            cases.append((wrong, "another customer artifact"))
            invented = json.loads(json.dumps(bom))
            invented["metadata"]["component"]["licenses"] = [{"license": {"id": "Elastic-2.0"}}]
            cases.append((invented, "invents a first-party grant"))
            for inventory, error in cases:
                with self.subTest(error=error):
                    entries[prefix + "bom.json"] = json.dumps(inventory).encode()
                    path = self.write_jar(root, source, entries)
                    with self.assertRaisesRegex(ValueError, error):
                        licenses.check_customer_jar(root, source, path)

    def test_missing_notice_and_unlicensed_dependency(self):
        for case in ("notice", "license"):
            with self.subTest(case=case), tempfile.TemporaryDirectory() as directory:
                root = self.fixture(directory)
                source = "plugins/perch"
                entries, prefix = self.entries(root, source)
                if case == "notice":
                    del entries[prefix + "third-party/org/example/dependency/1/LICENSE"]
                    error = "Missing preserved dependency"
                else:
                    bom = json.loads(entries[prefix + "bom.json"])
                    bom["components"][0]["licenses"] = []
                    entries[prefix + "bom.json"] = json.dumps(bom).encode()
                    error = "Missing dependency license"
                with self.assertRaisesRegex(ValueError, error):
                    licenses.check_customer_jar(root, source, self.write_jar(root, source, entries))

    def test_malformed_dependency_identity_fails_explicitly(self):
        for field, value, error in [("group", [], "Invalid dependency group"),
                                    ("version", {}, "lacks name/version"),
                                    ("purl", None, "Maven dependency identity"),
                                    ("purl", "pkg:maven/broken", "Invalid Maven dependency identity"),
                                    ("purl", "pkg:maven/org.example/dependency@../1", "Invalid Maven dependency identity")]:
            with self.subTest(field=field, value=value), tempfile.TemporaryDirectory() as directory:
                root = self.fixture(directory)
                source = "plugins/perch"
                entries, prefix = self.entries(root, source)
                bom = json.loads(entries[prefix + "bom.json"])
                bom["components"][0][field] = value
                entries[prefix + "bom.json"] = json.dumps(bom).encode()
                with self.assertRaisesRegex(ValueError, error):
                    licenses.check_customer_jar(root, source, self.write_jar(root, source, entries))

    def test_missing_included_core_apache_boundary(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            source = "tools/Java/dittoe-runner"
            entries, _ = self.entries(root, source)
            entries["META-INF/everyarrow/utilities/LICENSE"] = b"Wrong Apache terms"
            with self.assertRaisesRegex(ValueError, "included core boundary for utilities"):
                licenses.check_customer_jar(root, source, self.write_jar(root, source, entries))

    def test_embedded_driver_classes_fail_for_plugin_and_runner(self):
        for source in ("plugins/foundry-plugin", "tools/Java/dittoe-runner"):
            with self.subTest(source=source), tempfile.TemporaryDirectory() as directory:
                root = self.fixture(directory)
                entries, _ = self.entries(root, source)
                entries["org/mariadb/jdbc/Driver.class"] = b"not executed"
                with self.assertRaisesRegex(ValueError, "separately packaged MySQL/MariaDB"):
                    licenses.check_customer_jar(root, source, self.write_jar(root, source, entries))

    def test_duplicate_traversal_and_oversized_archive_metadata(self):
        for case in ("duplicate", "traversal", "oversized"):
            with self.subTest(case=case), tempfile.TemporaryDirectory() as directory:
                root = self.fixture(directory)
                source = "plugins/perch"
                entries, prefix = self.entries(root, source)
                if case == "traversal":
                    entries[prefix + "../LICENSE"] = b"unsafe"
                if case == "oversized":
                    entries[prefix + "large-notice"] = b"x" * (licenses.MAX_ENTRY_BYTES + 1)
                path = self.write_jar(root, source, entries)
                if case == "duplicate":
                    with warnings.catch_warnings():
                        warnings.simplefilter("ignore", UserWarning)
                        with ZipFile(path, "a") as jar:
                            jar.writestr(prefix + "LICENSE", entries[prefix + "LICENSE"])
                with self.assertRaisesRegex(ValueError, "duplicate archive|Unsafe archive|Oversized metadata"):
                    licenses.check_customer_jar(root, source, path)

    def test_missing_and_ambiguous_customer_artifact_fail(self):
        with tempfile.TemporaryDirectory() as directory:
            root = self.fixture(directory)
            source = "plugins/perch"
            with self.assertRaisesRegex(ValueError, "expected one built product JAR"):
                licenses.inspect_customer_artifacts(root, [source])
            entries, _ = self.entries(root, source)
            path = self.write_jar(root, source, entries)
            shutil.copyfile(path, path.with_name("second.jar"))
            with self.assertRaisesRegex(ValueError, "expected one built product JAR"):
                licenses.inspect_customer_artifacts(root, [source])


if __name__ == "__main__":
    unittest.main()
