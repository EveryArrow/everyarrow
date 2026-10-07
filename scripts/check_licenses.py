# SPDX-License-Identifier: Elastic-2.0
"""Inspect existing product source/artifacts; never build or execute dependencies."""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path, PurePosixPath
import re
import shutil
import sys
import tomllib
import xml.etree.ElementTree as ET
from zipfile import BadZipFile, ZipFile

NS = {"m": "http://maven.apache.org/POM/4.0.0"}
ELV2_HASH = "48255018b41fc0e965b1115af7e6779bc218bb8a6747d561da800d5022622aa2"
MAX_ENTRY_BYTES = 16 * 1024 * 1024
MAX_LEGAL_BYTES = 128 * 1024 * 1024
GENERATED_NOTICE_EXCLUSION = "**/META-INF/everyarrow/*/third-party/**"
LICENSE_NAMES = {
    "Elastic-2.0": "Elastic License 2.0",
    "BUSL-1.1": "Business Source License 1.1",
    "Apache-2.0": "Apache License, Version 2.0",
}


def require(condition: bool, message: str) -> None:
    if not condition:
        raise ValueError(message)


def normalized(data: bytes) -> bytes:
    return data.replace(b"\r\n", b"\n")


def license_id(data: bytes) -> str:
    text = normalized(data).decode("utf-8").lstrip()
    for identifier, heading in (("Elastic-2.0", "Elastic License 2.0"),
                                ("BUSL-1.1", "Business Source License 1.1"),
                                ("Apache-2.0", "Apache License")):
        if text.startswith(heading):
            return identifier
    raise ValueError("Unrecognized first-party license text")


def pom_text(pom: ET.Element, path: str) -> str:
    return pom.findtext(path, default="", namespaces=NS).strip()


def module_names(root: Path) -> list[str]:
    pom = ET.parse(root / "pom.xml").getroot()
    modules = [element.text or "" for element in pom.findall("m:modules/m:module", NS)]
    require(bool(modules), "Root POM has no modules")
    require(all(re.fullmatch(r"[A-Za-z0-9_-]+", name) for name in modules),
            "Invalid module path in root POM")
    require(len(modules) == len(set(modules)), "Duplicate root POM module")
    return modules


def check_notice_collection(config: ET.Element | None, source: str) -> None:
    """Collect transitive originals without recopying generated notice trees."""
    require(config is not None, f"{source}: dependency notice configuration missing")
    require(pom_text(config, "m:excludeTransitive") == "false"
            and pom_text(config, "m:includeScope") == "runtime",
            f"{source}: dependency notices must include transitive runtime dependencies")
    require(pom_text(config, "m:excludes") == GENERATED_NOTICE_EXCLUSION,
            f"{source}: exclude only generated EveryArrow notice trees")


def check_source(root: Path) -> list[str]:
    canonical = normalized((root / "licenses/ELASTIC-LICENSE-2.0.txt").read_bytes())
    require(hashlib.sha256(canonical).hexdigest() == ELV2_HASH, "Canonical ELv2 text changed")
    require(normalized((root / "scripts/LICENSE").read_bytes()) == canonical,
            "Scripts LICENSE must be unmodified ELv2")
    require((root / "scripts/NOTICE").is_file(), "Scripts NOTICE missing")
    license_map = (root / "LICENSES.md").read_text(encoding="utf-8")
    require("`scripts/` | Elastic License 2.0" in license_map, "Scripts grant missing in license map")
    root_identifier = license_id((root / "LICENSE").read_bytes())
    root_pom = ET.parse(root / "pom.xml").getroot()
    require(pom_text(root_pom, "m:licenses/m:license/m:name") == LICENSE_NAMES[root_identifier],
            "Root POM conflicts with root LICENSE")
    modules = module_names(root)
    for module in modules:
        directory = root / module
        identifier = license_id((directory / "LICENSE").read_bytes())
        if module in {"utilities", "dittoe-schema"}:
            require(identifier == "Apache-2.0", f"{module}: Apache boundary changed")
            historical = root / "licenses/historical/v0.6.0" / module / "LICENSE"
            require(normalized(historical.read_bytes()) == normalized((directory / "LICENSE").read_bytes()),
                    f"{module}: Apache text changed")
        map_name = "Apache License 2.0" if identifier == "Apache-2.0" else LICENSE_NAMES[identifier]
        require(f"| `{module}/` | {map_name}" in license_map,
                f"{module}: license map conflicts with LICENSE")
        pom = ET.parse(directory / "pom.xml").getroot()
        require(pom_text(pom, "m:licenses/m:license/m:name") == LICENSE_NAMES[identifier],
                f"{module}: POM conflicts with LICENSE")
        url = pom_text(pom, "m:licenses/m:license/m:url")
        require({"Elastic-2.0": "https://www.elastic.co/licensing/elastic-license",
                 "Apache-2.0": "https://www.apache.org/licenses/LICENSE-2.0",
                 "BUSL-1.1": "https://spdx.org/licenses/BUSL-1.1.html"}[identifier] == url,
                f"{module}: POM license URL conflicts with LICENSE")
        if identifier == "Elastic-2.0":
            require(normalized((directory / "LICENSE").read_bytes()) == canonical,
                    f"{module}: ELv2 terms were modified")
        resources = pom.findall("m:build/m:resources/m:resource", NS)
        legal_path = f"META-INF/everyarrow/{module}"
        own = [resource for resource in resources if pom_text(resource, "m:targetPath") == legal_path]
        require(len(own) == 1 and pom_text(own[0], "m:filtering") == "false",
                f"{module}: missing unfiltered module-specific legal resources")
        includes = {element.text for element in own[0].findall("m:includes/m:include", NS)}
        for name in ("LICENSE", "NOTICE", "LICENSE-NOTICE.md"):
            if (directory / name).is_file():
                require(name in includes, f"{module}: {name} not packaged")
        executions = pom.findall("m:build/m:plugins/m:plugin/m:executions/m:execution", NS)
        by_id = {pom_text(execution, "m:id"): execution for execution in executions}
        for name in ("package-dependency-inventory", "preserve-dependency-notices"):
            require(name in by_id, f"{module}: missing {name}")
            require(pom_text(by_id[name], "m:phase") == "prepare-package",
                    f"{module}: {name} must run before JAR/shade packaging")
        inventory = by_id["package-dependency-inventory"]
        require(pom_text(inventory, "m:configuration/m:outputDirectory").endswith(legal_path),
                f"{module}: inventory path collides with other modules")
        notices = by_id["preserve-dependency-notices"]
        check_notice_collection(notices.find("m:configuration", NS), module)
        require(pom_text(notices, "m:configuration/m:useRepositoryLayout") == "true",
                f"{module}: upstream notice paths may collide")
        # Existing file headers must agree with the active grant; retain copyright holders.
        conflicting = "Business Source License 1.1" if identifier == "Elastic-2.0" else None
        if conflicting:
            for source in (directory / "src").rglob("*.java"):
                require(conflicting not in source.read_text(encoding="utf-8"),
                        f"{source}: stale BSL source header")
    event_identifier = license_id((root / "event-manager/LICENSE").read_bytes())
    dockerfile = (root / "event-manager/Dockerfile").read_text(encoding="utf-8")
    require(f'org.opencontainers.image.licenses="{event_identifier}"' in dockerfile,
            "Event Manager Docker license label conflicts with current first-party grant")
    require("target/classes/META-INF/everyarrow/event-manager/" in dockerfile,
            "Event Manager Docker image lacks its accessible legal bundle")
    dockerignore = (root / "event-manager/.dockerignore").read_text(encoding="utf-8")
    require("!target/classes/META-INF/everyarrow/event-manager/**" in dockerignore,
            "Docker context excludes legal evidence")
    schema_license = normalized((root / "dittoe-schema/LICENSE").read_bytes())
    for language in ("c", "cpp", "csharp", "python", "vbnet"):
        sdk = root / "dittoe-schema/sdk" / language
        require(normalized((sdk / "LICENSE").read_bytes()) == schema_license,
                f"{language} SDK terms conflict with canonical Apache schema grant")
    python_metadata = tomllib.loads((root / "dittoe-schema/sdk/python/pyproject.toml").read_text(encoding="utf-8"))
    require(python_metadata["project"].get("license") == {"file": "LICENSE"},
            "Python SDK must package the canonical Apache license file")
    for language, suffix in (("csharp", "csproj"), ("vbnet", "vbproj")):
        project = ET.parse(root / f"dittoe-schema/sdk/{language}/DittoeSDK/DittoeSDK.{suffix}").getroot()
        require(project.findtext("PropertyGroup/PackageLicenseExpression") == "Apache-2.0",
                f"{language} SDK package license conflicts with Apache boundary")
        require(any(item.get("Include") == "../LICENSE" and item.get("Pack") == "true"
                    for item in project.findall("ItemGroup/None")),
                f"{language} SDK package omits Apache terms")
    return modules


def check_customer_source(root: Path) -> list[str]:
    """Check packaging inputs for the selected plugins and canonical worker.

    A preserved rights checkpoint is evidence, not permission to redistribute.
    Actual JAR/layer checks and rights eligibility remain separate release gates.
    """
    root = root.resolve()
    surface = json.loads((root / "builds/event-manager-surfaces/everyarrow-public.json").read_text(encoding="utf-8"))
    require(isinstance(surface, dict), "Customer surface must be an object")
    plugins = surface.get("plugins")
    require(isinstance(plugins, list) and bool(plugins), "Customer surface has no plugin list")
    sources = []
    for plugin in plugins:
        require(isinstance(plugin, dict), "Invalid customer plugin entry")
        source = plugin.get("source", "")
        require(isinstance(source, str) and re.fullmatch(r"plugins/[A-Za-z0-9][A-Za-z0-9_.-]*", source) is not None
                and source.split("/")[-1] not in {".", ".."}, "Unsafe customer plugin source")
        require(source not in sources, "Duplicate customer plugin source")
        sources.append(source)
    sources.append("tools/Java/dittoe-runner")
    seen_artifacts = set()
    for source in sources:
        directory = (root / source).resolve()
        require(directory.is_relative_to(root), f"{source}: source resolves outside product")
        pom_path = directory / "pom.xml"
        require(pom_path.resolve().is_relative_to(root), f"{source}: POM resolves outside product")
        pom = ET.parse(pom_path).getroot()
        artifact_id = pom_text(pom, "m:artifactId")
        require(re.fullmatch(r"[A-Za-z0-9][A-Za-z0-9_.-]*", artifact_id) is not None,
                f"{source}: invalid artifact id")
        require(artifact_id not in seen_artifacts, "Duplicate customer artifact id")
        seen_artifacts.add(artifact_id)
        legal_path = f"META-INF/everyarrow/{artifact_id}"
        expected_directory = "${project.basedir}" if source == "tools/Java/dittoe-runner" else "${project.basedir}/.."
        rights_directory = directory if source == "tools/Java/dittoe-runner" else directory.parent
        rights_file = rights_directory / "LICENSE"
        require(rights_file.resolve().is_relative_to(root) and rights_file.is_file(),
                f"{source}: current rights boundary missing or outside product")
        resources = pom.findall("m:build/m:resources/m:resource", NS)
        require(any(pom_text(resource, "m:directory") == "src/main/resources"
                    and pom_text(resource, "m:filtering") == "false" for resource in resources),
                f"{source}: default runtime resources were lost")
        own = [resource for resource in resources if pom_text(resource, "m:targetPath") == legal_path]
        require(len(own) == 1 and pom_text(own[0], "m:filtering") == "false"
                and pom_text(own[0], "m:directory") == expected_directory,
                f"{source}: legal resources must preserve the existing unfiltered rights boundary")
        includes = {element.text for element in own[0].findall("m:includes/m:include", NS)}
        for name in ("LICENSE", "NOTICE", "LICENSE-NOTICE.md"):
            if (rights_directory / name).is_file():
                require(name in includes, f"{source}: {name} not packaged")
        executions = pom.findall("m:build/m:plugins/m:plugin/m:executions/m:execution", NS)
        for name, expected_goal in (("package-dependency-inventory", "makeBom"),
                                    ("preserve-dependency-notices", "unpack-dependencies")):
            matches = [execution for execution in executions if pom_text(execution, "m:id") == name]
            require(len(matches) == 1, f"{source}: missing or duplicate {name}")
            execution = matches[0]
            require(pom_text(execution, "m:phase") == "prepare-package"
                    and pom_text(execution, "m:goals/m:goal") == expected_goal,
                    f"{source}: {name} must run before JAR/shade packaging")
            config = execution.find("m:configuration", NS)
            require(config is not None, f"{source}: {name} configuration missing")
            expected_output = "${project.build.outputDirectory}/" + legal_path
            if name == "package-dependency-inventory":
                require(pom_text(config, "m:outputDirectory") == expected_output
                        and pom_text(config, "m:outputFormat") == "json"
                        and pom_text(config, "m:includeLicenseText") == "true",
                        f"{source}: incomplete or colliding inventory metadata")
                for scope in ("Test", "Provided", "System"):
                    require(pom_text(config, f"m:include{scope}Scope") == "false",
                            f"{source}: inventory includes non-distributed {scope.lower()} scope")
            else:
                check_notice_collection(config, source)
                require(pom_text(config, "m:outputDirectory") == expected_output + "/third-party"
                        and pom_text(config, "m:useRepositoryLayout") == "true"
                        and pom_text(config, "m:includeScope") == "runtime",
                        f"{source}: dependency notices may be omitted or collide")
                patterns = pom_text(config, "m:includes")
                for name_pattern in ("LICENSE", "license", "NOTICE", "notice", "COPYING", "COPYRIGHT", "AUTHORS"):
                    require(f"**/*{name_pattern}*" in patterns, f"{source}: upstream {name_pattern} preservation missing")
    return sources


def safe_legal_entry(name: str) -> PurePosixPath:
    path = PurePosixPath(name)
    require(not path.is_absolute() and ".." not in path.parts and "\\" not in name
            and ":" not in name and path.as_posix() == name,
            f"Unsafe archive path: {name}")
    require(re.search(r"/third-party/.*/META-INF/everyarrow/[^/]+/third-party/", name) is None,
            f"Recursively bundled EveryArrow dependency notices: {name}")
    return path


def read_entry(jar: ZipFile, name: str) -> bytes:
    try:
        info = jar.getinfo(name)
    except KeyError as error:
        raise ValueError(f"{jar.filename}: missing {name}") from error
    require(info.file_size <= MAX_ENTRY_BYTES, f"Oversized metadata entry: {name}")
    return jar.read(info)


def check_inventory(bom: dict, names: list[str], prefix: str) -> None:
    for name in names:
        if name.startswith(prefix) and not name.endswith("/"):
            safe_legal_entry(name)
    require(isinstance(bom, dict) and bom.get("bomFormat") == "CycloneDX" and bool(bom.get("specVersion")),
            "Missing or invalid CycloneDX inventory")
    components = bom.get("components", [])
    require(isinstance(components, list), "Invalid dependency component list")
    for component in components:
        require(isinstance(component, dict), "Invalid dependency component")
        require(isinstance(component.get("name"), str) and bool(component["name"].strip())
                and isinstance(component.get("version"), str) and bool(component["version"].strip()),
                "Dependency inventory lacks name/version")
        require(component.get("group") is None or isinstance(component["group"], str),
                "Invalid dependency group")
        purl_value = component.get("purl")
        require(isinstance(purl_value, str) and purl_value.startswith("pkg:maven/"),
                "Missing or unsupported Maven dependency identity")
        licenses = component.get("licenses", [])
        require(isinstance(licenses, list) and all(isinstance(item, dict) for item in licenses),
                "Invalid dependency license metadata")
        assertions = []
        for item in licenses:
            assertion = item.get("expression")
            license_data = item.get("license", {})
            require(isinstance(license_data, dict), "Invalid dependency license object")
            assertion = assertion or license_data.get("id") or license_data.get("name")
            if isinstance(assertion, str) and assertion.strip().upper() not in {
                "", "UNKNOWN", "NOASSERTION", "NONE", "UNLICENSED"
            }:
                assertions.append(assertion)
        require(bool(assertions),
                f"Missing dependency license: {component['name']}")
        # Check preserved upstream files, not just an inferred SBOM license label.
        from urllib.parse import unquote
        purl = unquote(purl_value.split("?", 1)[0])
        match = re.fullmatch(r"pkg:maven/([A-Za-z0-9_.-]+)/([A-Za-z0-9_.-]+)@([^/\\\s:@?#]+)", purl)
        require(match is not None, f"Invalid Maven dependency identity: {purl}")
        group, artifact, version = match.groups()
        require(group not in {".", ".."} and artifact not in {".", ".."} and version not in {".", ".."},
                f"Unsafe Maven dependency identity: {purl}")
        coordinate_prefix = f"{prefix}third-party/{group.replace('.', '/')}/{artifact}/{version}/"
        files = [name for name in names if name.startswith(coordinate_prefix)
                 and not name.endswith("/")]
        require(bool(files), f"Missing preserved dependency terms/notices: {purl}")


def find_module_jar(root: Path, module: str) -> Path:
    candidates = [file for file in (root / module / "target").glob("*.jar")
                  if not file.name.startswith("original-")
                  and not re.search(r"-(sources|javadoc|tests)\.jar$", file.name)]
    shaded = [file for file in candidates if file.name.endswith("-shaded.jar")]
    if shaded:
        candidates = shaded
    require(len(candidates) == 1, f"{module}: expected one built product JAR, found {candidates}")
    return candidates[0]


def check_jar(root: Path, module: str, path: Path) -> dict[str, bytes]:
    legal: dict[str, bytes] = {}
    with ZipFile(path) as jar:
        names = jar.namelist()
        require(len(names) == len(set(names)), f"{path}: duplicate archive entries")
        own_prefix = f"META-INF/everyarrow/{module}/"
        for name in ("LICENSE", "NOTICE", "LICENSE-NOTICE.md"):
            source = root / module / name
            if source.is_file():
                require(normalized(read_entry(jar, own_prefix + name)) == normalized(source.read_bytes()),
                        f"{path}: packaged {name} conflicts with source")
        for name in ("LICENSES.md", "NOTICE"):
            require(normalized(read_entry(jar, own_prefix + "repository/" + name))
                    == normalized((root / name).read_bytes()),
                    f"{path}: packaged repository {name} conflicts with source")
        bom = json.loads(read_entry(jar, own_prefix + "bom.json"))
        pom = ET.parse(root / module / "pom.xml").getroot()
        component = bom.get("metadata", {}).get("component", {})
        require(component.get("name") == pom_text(pom, "m:artifactId")
                and component.get("version") == pom_text(pom, "m:version"),
                f"{path}: SBOM describes another artifact")
        identifier = license_id((root / module / "LICENSE").read_bytes())
        declared = component.get("licenses", [])
        require(any(isinstance(item, dict) and isinstance(item.get("license"), dict)
                    and (item["license"].get("id") == identifier
                         or item["license"].get("name") == LICENSE_NAMES[identifier])
                    for item in declared), f"{path}: SBOM first-party license conflicts with source")
        runtime_dependencies = [dependency for dependency in pom.findall("m:dependencies/m:dependency", NS)
                                if pom_text(dependency, "m:scope") not in {"test", "provided", "system"}]
        require(not runtime_dependencies or bool(bom.get("components")),
                f"{path}: SBOM lacks declared runtime dependencies")
        check_inventory(bom, names, own_prefix)
        if module == "dittoe-engine":
            require(not any(name.startswith(("com/mysql/", "org/mariadb/")) for name in names),
                    "DITTOE Engine embeds a separately licensed MySQL driver")
        if module in {"dittoe-engine", "event-manager"}:
            for included in ("utilities", "dittoe-schema"):
                # Event Manager currently embeds Utilities; DITTOE Engine embeds both.
                if included == "dittoe-schema" and module == "event-manager":
                    continue
                require(normalized(read_entry(jar, f"META-INF/everyarrow/{included}/LICENSE"))
                        == normalized((root / included / "LICENSE").read_bytes()),
                        f"{path}: missing/conflicting Apache boundary for {included}")
        for info in jar.infolist():
            if info.filename.startswith("META-INF/everyarrow/") and not info.is_dir():
                safe_legal_entry(info.filename)
                require(sum(len(value) for value in legal.values()) + info.file_size <= MAX_LEGAL_BYTES,
                        f"{path}: legal bundle exceeds inspection limit")
                legal[info.filename.removeprefix("META-INF/everyarrow/")] = read_entry(jar, info.filename)
    return legal


def check_drivers(root: Path, engine_jar: Path) -> list[Path]:
    pom = ET.parse(root / "dittoe-engine/pom.xml").getroot()
    version = pom_text(pom, "m:properties/m:mariadb.connector.version")
    require(bool(re.fullmatch(r"[0-9.]+", version)), "Missing driver version")
    directory = root / "dittoe-engine/target/drivers"
    binary = directory / f"mariadb-java-client-{version}.jar"
    sources = directory / f"mariadb-java-client-{version}-sources.jar"
    notice = directory / "MARIADB-CONNECTOR-J-NOTICE.txt"
    for file in (binary, sources, notice):
        require(file.is_file(), f"Missing replaceable driver/source/notice: {file}")
    with ZipFile(binary) as jar:
        require(any(name.startswith("org/mariadb/jdbc/") and name.endswith(".class")
                    for name in jar.namelist()), "Driver binary contains no MariaDB implementation")
        terms = [name for name in jar.namelist() if "license" in name.lower()
                 or "copying" in name.lower()]
        require(bool(terms), "MariaDB binary lacks its upstream license")
    with ZipFile(sources) as jar:
        require(any(name.startswith("org/mariadb/jdbc/") and name.endswith(".java")
                    for name in jar.namelist()), "Driver source archive contains no MariaDB source")
    with ZipFile(engine_jar) as jar:
        manifest = read_entry(jar, "META-INF/MANIFEST.MF").decode("utf-8").replace("\r\n ", "").replace("\n ", "")
        require(f"drivers/{binary.name}" in manifest, "Engine lost replaceable driver Class-Path")
    text = notice.read_text(encoding="utf-8")
    require("${" not in text and sources.name in text and "LGPL-2.1-or-later" in text,
            "Driver notice is incomplete or unfiltered")
    return [binary, sources, notice]


def inspect_artifacts(root: Path, modules: list[str]) -> tuple[dict[str, dict[str, bytes]], list[Path]]:
    jars = {module: find_module_jar(root, module) for module in modules}
    bundles = {module: check_jar(root, module, path) for module, path in jars.items()}
    drivers = check_drivers(root, jars["dittoe-engine"])
    return bundles, drivers


def check_customer_jar(root: Path, source: str, path: Path) -> dict[str, bytes]:
    """Inspect an existing customer JAR without executing it or granting rights."""
    directory = root / source
    pom = ET.parse(directory / "pom.xml").getroot()
    artifact_id = pom_text(pom, "m:artifactId")
    rights_directory = directory if source == "tools/Java/dittoe-runner" else directory.parent
    prefix = f"META-INF/everyarrow/{artifact_id}/"
    with ZipFile(path) as jar:
        names = jar.namelist()
        require(len(names) == len(set(names)), f"{path}: duplicate archive entries")
        for name in ("LICENSE", "NOTICE", "LICENSE-NOTICE.md"):
            rights_file = rights_directory / name
            if rights_file.is_file():
                require(normalized(read_entry(jar, prefix + name)) == normalized(rights_file.read_bytes()),
                        f"{path}: packaged {name} conflicts with current rights boundary")
        bom = json.loads(read_entry(jar, prefix + "bom.json"))
        require(isinstance(bom, dict), f"{path}: invalid customer inventory")
        metadata = bom.get("metadata", {})
        require(isinstance(metadata, dict), f"{path}: invalid customer inventory metadata")
        component = metadata.get("component", {})
        require(isinstance(component, dict)
                and component.get("name") == artifact_id
                and component.get("version") == pom_text(pom, "m:version"),
                f"{path}: SBOM describes another customer artifact")
        declared = component.get("licenses", [])
        require(isinstance(declared, list), f"{path}: invalid first-party license assertions")
        pom_licenses = pom.findall("m:licenses/m:license", NS)
        if not pom_licenses:
            require(not declared, f"{path}: SBOM invents a first-party grant absent from its POM")
        else:
            identifier = license_id((rights_directory / "LICENSE").read_bytes())
            require(any(isinstance(item, dict) and isinstance(item.get("license"), dict)
                        and (item["license"].get("id") == identifier
                             or item["license"].get("name") == LICENSE_NAMES[identifier])
                        for item in declared), f"{path}: SBOM first-party license conflicts with source")
        dependencies = [dependency for dependency in pom.findall("m:dependencies/m:dependency", NS)
                        if pom_text(dependency, "m:scope") not in {"test", "provided", "system"}]
        require(not dependencies or bool(bom.get("components")),
                f"{path}: SBOM lacks declared runtime dependencies")
        check_inventory(bom, names, prefix)
        core_coordinates = {}
        for module in module_names(root):
            core_pom = ET.parse(root / module / "pom.xml").getroot()
            coordinates = (pom_text(core_pom, "m:groupId"), pom_text(core_pom, "m:artifactId"))
            core_coordinates[coordinates] = module
        included_modules = set()
        for dependency in dependencies:
            coordinates = (pom_text(dependency, "m:groupId"), pom_text(dependency, "m:artifactId"))
            if coordinates in core_coordinates:
                included_modules.add(core_coordinates[coordinates])
        # The generated inventory includes transitive dependencies; preserve their
        # module-specific boundaries too, without recreating Maven resolution.
        for dependency in bom.get("components", []):
            coordinates = (dependency.get("group"), dependency.get("name"))
            if coordinates in core_coordinates:
                included_modules.add(core_coordinates[coordinates])
        for module in included_modules:
            require(normalized(read_entry(jar, f"META-INF/everyarrow/{module}/LICENSE"))
                    == normalized((root / module / "LICENSE").read_bytes()),
                    f"{path}: missing/conflicting included core boundary for {module}")
        require(not any(name.startswith(("com/mysql/", "org/mariadb/")) and name.endswith(".class")
                        for name in names), f"{path}: embeds a separately packaged MySQL/MariaDB driver")
        legal = {}
        total_bytes = 0
        for info in jar.infolist():
            if info.filename.startswith("META-INF/everyarrow/") and not info.is_dir():
                safe_legal_entry(info.filename)
                total_bytes += info.file_size
                require(total_bytes <= MAX_LEGAL_BYTES, f"{path}: legal bundle exceeds inspection limit")
                legal[info.filename.removeprefix("META-INF/everyarrow/")] = read_entry(jar, info.filename)
        return legal


def inspect_customer_artifacts(root: Path, sources: list[str]) -> dict[str, dict[str, bytes]]:
    bundles = {}
    for source in sources:
        if source == "tools/Java/dittoe-runner":
            # The existing artifact builder exports this exact shaded filename;
            # Maven may also leave its unshaded versioned JAR in target.
            path = root / source / "target/dittoe-runner.jar"
            require(path.is_file(), f"Missing canonical Runner JAR: {path}")
        else:
            path = find_module_jar(root, source)
        bundles[source] = check_customer_jar(root, source, path)
    return bundles


def stage_bundle(root: Path, destination: Path, bundles: dict[str, dict[str, bytes]], drivers: list[Path],
                 *, customer_artifacts: bool = False) -> None:
    require(not destination.exists(), f"Stage destination already exists: {destination}")
    require(not destination.is_relative_to(root / "scripts") and destination != root,
            "Stage destination must not replace source")
    destination.mkdir(parents=True)
    for name in ("LICENSE", "LICENSES.md", "NOTICE"):
        shutil.copyfile(root / name, destination / name)
    for module, entries in bundles.items():
        for name, data in entries.items():
            relative = safe_legal_entry(name)
            file = destination / "artifacts" / module / Path(*relative.parts)
            file.parent.mkdir(parents=True, exist_ok=True)
            file.write_bytes(data)
    for source in drivers:
        directory = destination / "drivers"
        directory.mkdir(exist_ok=True)
        shutil.copyfile(source, directory / source.name)
    inventory = {file.relative_to(destination).as_posix(): hashlib.sha256(file.read_bytes()).hexdigest()
                 for file in sorted(destination.rglob("*")) if file.is_file()}
    (destination / "bundle-inventory.json").write_text(
        json.dumps({"schemaVersion": 1, "scope": "existing-core-and-customer-jars" if customer_artifacts
                    else "existing-core-artifacts-only",
                    "legalApproval": "required-before-distribution", "sha256": inventory}, indent=2) + "\n",
        encoding="utf-8")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--root", type=Path, default=Path(__file__).resolve().parents[1])
    parser.add_argument("--artifacts", action="store_true")
    parser.add_argument("--customer-source", action="store_true",
                        help="Also inspect selected plugin and runner legal-resource source configuration")
    parser.add_argument("--customer-artifacts", action="store_true",
                        help="Inspect existing core, selected plugin and runner JARs (implies --artifacts and --customer-source)")
    parser.add_argument("--stage", type=Path, help="New destination for legal resources from the inspected JARs")
    args = parser.parse_args()
    try:
        root = args.root.resolve()
        modules = check_source(root)
        customers = check_customer_source(root) if args.customer_source or args.customer_artifacts else []
        inspect = args.artifacts or args.customer_artifacts
        require(inspect or not args.stage, "--stage requires --artifacts or --customer-artifacts")
        if inspect:
            bundles, drivers = inspect_artifacts(root, modules)
            if args.customer_artifacts:
                bundles.update(inspect_customer_artifacts(root, customers))
            if args.stage:
                stage_bundle(root, args.stage.resolve(), bundles, drivers,
                             customer_artifacts=args.customer_artifacts)
        print(f"License {'source/artifact' if inspect else 'source'} checks passed for {len(modules)} modules.")
        if customers:
            if args.customer_artifacts:
                print(f"Customer JAR legal-resource checks passed for {len(customers)} components; images, Console and installer/AMI packages require separate review.")
            else:
                print(f"Customer legal-resource source checks passed for {len(customers)} components; use --customer-artifacts for their existing JARs.")
        print("Rights paperwork and exact customer distribution/legal review remain required; no approval is asserted.")
        return 0
    except (ValueError, OSError, ET.ParseError, BadZipFile, tomllib.TOMLDecodeError) as error:
        print(f"License check failed: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
