import collections
import configparser
import json
import os
import re
import sys
import tomllib

from packageurl import PackageURL

KASPER_ECOSYSTEMS = {"npm", "PyPI", "Maven", "Go", "crates.io", "Packagist", "RubyGems", "NuGet", "SwiftURL", "Pub", "GitHub Actions", "docker"}
EXCLUDED_DIRECTORIES = {"node_modules", "bower_components", "jspm_packages", "vendor", "third_party", "Pods", "Carthage", ".yarn", ".venv", "venv", "site-packages", "__pycache__", ".git", "testdata", "__fixtures__"}
FIXTURE_PARENTS = {"test", "tests", "spec"}
PURL_ECOSYSTEMS = {
    "npm": "npm",
    "pypi": "PyPI",
    "maven": "Maven",
    "golang": "Go",
    "cargo": "crates.io",
    "composer": "Packagist",
    "gem": "RubyGems",
    "nuget": "NuGet",
    "pub": "Pub",
    "swift": "SwiftURL",
    "cocoapods": "CocoaPods",
    "hex": "Hex",
    "github": "GitHub Actions",
    "githubactions": "GitHub Actions",
    "conan": "ConanCenter",
    "cran": "CRAN",
    "hackage": "Hackage",
    "docker": "docker",
    "oci": "docker",
    "deb": "Debian",
    "apk": "Alpine",
    "rpm": "RPM",
    "alpm": "Arch",
    "opam": "opam",
    "luarocks": "LuaRocks",
    "cpan": "CPAN",
    "bitnami": "Bitnami",
    "julia": "Julia",
    "nix": "Nix",
}
OSV_ECOSYSTEM_ALIASES = {"Github Actions": "GitHub Actions", "Swift": "SwiftURL"}
GO_PSEUDO_PACKAGES = {"stdlib", "toolchain"}
ACTION_FULL_VERSION = re.compile(r"[vV]?[0-9]+\.[0-9]+\.[0-9]+(\.[0-9]+)*(-[0-9A-Za-z.-]+)?(\+[0-9A-Za-z.-]+)?")
RUBY_PLATFORM = re.compile(r"-(x86_64|x86|x64|i386|i686|arm64|armv\d\w*|arm|aarch64|universal|java|jruby|mswin\w*|mingw\w*|darwin|linux|musl|freebsd|solaris)([-.].*)?$")
GENERIC_EXTENSIONS = (".csproj", ".fsproj", ".vbproj", ".gemspec", ".jar", ".war", ".ear", ".aar", ".whl", ".egg", ".exe", ".dll", ".so", ".dylib", ".nupkg", ".cabal", ".rockspec", ".podspec", ".nuspec", ".sln", ".props", ".apk", ".zip", ".tgz")
CI_ECOSYSTEMS = {"GitHub Actions"}
SCOPES = [("all", "every ecosystem"), ("code", "every ecosystem except GitHub Actions"), ("supported", "ecosystems Kasper supports"), ("in-scope", "supported, outside excluded directories")]


def normal_name(ecosystem, name):
    name = name.strip()
    if ecosystem == "PyPI":
        return re.sub(r"[-_.]+", "-", name).lower()
    if ecosystem == "crates.io":
        return name.lower().replace("_", "-")
    if ecosystem == "docker":
        name = name.lower()
        for prefix in ("docker.io/", "index.docker.io/", "registry-1.docker.io/"):
            if name.startswith(prefix):
                name = name[len(prefix):]
        return name[len("library/"):] if name.startswith("library/") else name
    if ecosystem == "GitHub Actions":
        return "/".join(name.lower().split("/")[:2])
    if ecosystem == "SwiftURL":
        name = re.sub(r"^[a-z]+://", "", name.lower())
        return name[:-4] if name.endswith(".git") else name
    return name.lower()


def normal_version(ecosystem, version):
    version = (version or "").strip()
    if version.upper() in ("", "UNKNOWN", "*", "LATEST") and ecosystem != "docker":
        return ""
    if ecosystem in ("Go", "Packagist", "npm", "crates.io", "NuGet", "Pub", "SwiftURL") and re.match(r"^[vV]\d", version):
        version = version[1:]
    if ecosystem == "GitHub Actions":
        return version.lstrip("vV") if ACTION_FULL_VERSION.fullmatch(version) else ""
    if ecosystem == "RubyGems":
        version = RUBY_PLATFORM.sub("", version)
    if ecosystem == "PyPI":
        version = version.lower().lstrip("=")
    return version


def relative(path, prefix=""):
    if prefix and path.startswith(prefix):
        path = path[len(prefix):]
    return path.lstrip("/")


def excluded_by_design(path):
    parts = path.split("/")[:-1]
    for index, part in enumerate(parts):
        if part in EXCLUDED_DIRECTORIES:
            return True
        if part in FIXTURE_PARENTS and index + 1 < len(parts) and parts[index + 1] == "fixtures":
            return True
    return False


class PackageSet:
    def __init__(self):
        self.locations = collections.defaultdict(set)
        self.versions = collections.defaultdict(set)

    def add(self, ecosystem, name, version, location):
        if not ecosystem or not name:
            return
        name = normal_name(ecosystem, name)
        if ecosystem == "Go" and name in GO_PSEUDO_PACKAGES:
            return
        version = normal_version(ecosystem, version)
        key = (ecosystem, name)
        self.versions[key].add(version)
        if location:
            self.locations[key].add(location)

    def names(self, scope="all"):
        return {key for key in self.versions if self.in_scope(key, scope)}

    def exact(self, scope="all"):
        return {key + (version,) for key in self.names(scope) for version in self.versions[key] if version}

    def in_scope(self, key, scope):
        if scope == "all":
            return True
        if scope == "code":
            return key[0] not in CI_ECOSYSTEMS
        if key[0] not in KASPER_ECOSYSTEMS:
            return False
        if scope == "supported":
            return True
        locations = self.locations.get(key)
        return not locations or any(not excluded_by_design(path) for path in locations)

    def merge(self, other):
        for key, versions in other.versions.items():
            self.versions[key] |= versions
        for key, locations in other.locations.items():
            self.locations[key] |= locations


def own_names_in(path, base):
    text = read_text(path)
    try:
        if base == "package.json":
            return [("npm", json.loads(text).get("name") or "")]
        if base == "composer.json":
            return [("Packagist", json.loads(text).get("name") or "")]
        if base == "pyproject.toml":
            document = tomllib.loads(text)
            return [("PyPI", document.get("project", {}).get("name") or ""), ("PyPI", document.get("tool", {}).get("poetry", {}).get("name") or "")]
        if base == "Cargo.toml":
            return [("crates.io", tomllib.loads(text).get("package", {}).get("name") or "")]
        if base == "setup.cfg":
            parser = configparser.ConfigParser(interpolation=None)
            parser.read_string(text)
            return [("PyPI", parser.get("metadata", "name", fallback=""))]
    except (ValueError, AttributeError, configparser.Error, tomllib.TOMLDecodeError):
        return []
    if base == "go.mod":
        match = re.search(r"^module\s+\"?([^\s\"]+)", text, re.MULTILINE)
        return [("Go", match.group(1))] if match else []
    if base == "pubspec.yaml":
        match = re.search(r"^name:\s*['\"]?([A-Za-z0-9_]+)", text, re.MULTILINE)
        return [("Pub", match.group(1))] if match else []
    if base.endswith(".gemspec"):
        return [("RubyGems", name) for name in re.findall(r"\.name\s*=\s*['\"]([^'\"]+)['\"]", text)]
    return []


def own_packages(repository):
    names = set()
    wanted = {"package.json", "composer.json", "pyproject.toml", "Cargo.toml", "setup.cfg", "go.mod", "pubspec.yaml"}
    for directory, subdirectories, files in os.walk(repository):
        relative_directory = os.path.relpath(directory, repository)
        subdirectories[:] = [d for d in subdirectories if not excluded_by_design(os.path.normpath(os.path.join(relative_directory, d, "x")))]
        for base in files:
            if base not in wanted and not base.endswith(".gemspec"):
                continue
            path = os.path.join(directory, base)
            if os.path.islink(path) or os.path.getsize(path) > 5_000_000:
                continue
            for ecosystem, name in own_names_in(path, base):
                if isinstance(name, str) and name.strip():
                    names.add((ecosystem, normal_name(ecosystem, name)))
    return names


def drop_own(packages, own):
    dropped = 0
    for key in list(packages.versions):
        if key in own or key[1].startswith((".", "/")):
            del packages.versions[key]
            packages.locations.pop(key, None)
            dropped += 1
    return dropped


def load_json(path):
    try:
        with open(path, "rb") as handle:
            return json.loads(handle.read().decode("utf-8"))
    except (OSError, ValueError):
        return None


def read_text(path):
    try:
        with open(path, encoding="utf-8", errors="replace") as handle:
            return handle.read()
    except OSError:
        return ""


def read_pairs(path):
    pairs = {}
    for line in read_text(path).splitlines():
        key, _, value = line.partition("\t")
        if key:
            pairs[key] = value
    return pairs


def read_status(directory, tool):
    fields = read_text(os.path.join(directory, f"{tool}.status")).split()
    exit_code = int(fields[0]) if fields and fields[0].lstrip("-").isdigit() else None
    seconds = float(fields[1]) if len(fields) > 1 else None
    return exit_code, seconds


def kasper_ecosystem(component):
    component_type = component.get("type")
    if component_type == "container":
        return "docker"
    if component_type != "library":
        return ""
    try:
        purl_type = PackageURL.from_string(component.get("purl") or "").type
    except ValueError:
        return ""
    return PURL_ECOSYSTEMS.get(purl_type, purl_type)


def kasper_name(component, ecosystem):
    name, group = component.get("name", ""), component.get("group")
    if not group:
        return name
    return f"{group}:{name}" if ecosystem == "Maven" else f"{group}/{name}"


def kasper_packages(document):
    packages = PackageSet()
    runtimes = set()
    sources = set()
    for component in document.get("components", []):
        occurrences = component.get("evidence", {}).get("occurrences", [])
        source = relative(occurrences[0].get("location", "") if occurrences else "")
        if source:
            sources.add(source)
        if component.get("type") == "platform":
            runtimes.add((component.get("name", ""), component.get("version", "")))
            continue
        ecosystem = kasper_ecosystem(component)
        packages.add(ecosystem, kasper_name(component, ecosystem), component.get("version", ""), source)
    return packages, runtimes, sources


def purl_identity(purl):
    try:
        parsed = PackageURL.from_string(purl)
    except ValueError:
        return None
    ecosystem = PURL_ECOSYSTEMS.get(parsed.type, parsed.type)
    if ecosystem == "Maven":
        name = f"{parsed.namespace}:{parsed.name}" if parsed.namespace else parsed.name
    elif parsed.namespace:
        name = f"{parsed.namespace}/{parsed.name}"
    else:
        name = parsed.name
    return ecosystem, name, parsed.version or ""


def syft_packages(document):
    packages = PackageSet()
    for artifact in document.get("artifacts", []):
        purl = artifact.get("purl") or ""
        if not purl:
            continue
        identity = purl_identity(purl)
        if identity is None:
            continue
        ecosystem, name, purl_version = identity
        version = artifact.get("version") or purl_version
        locations = [relative(location.get("path", "")) for location in artifact.get("locations", [])] or [""]
        for location in locations:
            packages.add(ecosystem, name, version, location)
    return packages


def osv_packages(document):
    packages = PackageSet()
    for result in document.get("results", []) or []:
        location = relative(result.get("source", {}).get("path", ""), "/src")
        for entry in result.get("packages", []) or []:
            package = entry.get("package", {})
            ecosystem = OSV_ECOSYSTEM_ALIASES.get(package.get("ecosystem", ""), package.get("ecosystem", ""))
            name = package.get("name", "")
            version = package.get("version", "")
            if (not ecosystem or ":" in ecosystem) and package.get("purl"):
                identity = purl_identity(package["purl"])
                if identity:
                    ecosystem, name, purl_version = identity
                    version = version or purl_version
            packages.add(ecosystem.split(":")[0], name, version, location)
    return packages


def scanner_result(directory, tool, parse, own):
    exit_code, seconds = read_status(directory, tool)
    document = load_json(os.path.join(directory, f"{tool}.json"))
    accepted = {"syft": {0}, "osv": {0, 1}}[tool]
    if exit_code == 124:
        return {"status": "timeout", "exit": exit_code, "seconds": seconds}, None
    if exit_code not in accepted or not isinstance(document, dict):
        error = read_text(os.path.join(directory, f"{tool}.stderr")).strip().splitlines()
        return {"status": "error", "exit": exit_code, "seconds": seconds, "message": error[-1][:200] if error else ""}, None
    packages = parse(document)
    dropped = drop_own(packages, own)
    return {"status": "ok", "exit": exit_code, "seconds": seconds, "packages": len(packages.names()), "own_dropped": dropped}, packages


def counts(reference, kasper, scope):
    reference_exact, reference_names = reference.exact(scope), reference.names(scope)
    kasper_exact, kasper_names = kasper.exact(), kasper.names()
    return {
        "reference_exact": len(reference_exact),
        "matched_exact": len(reference_exact & kasper_exact),
        "reference_names": len(reference_names),
        "matched_names": len(reference_names & kasper_names),
    }


def analyse_repository(directory, repository):
    meta = read_pairs(os.path.join(directory, "meta.tsv"))
    analysis = {"meta": meta}
    if meta.get("clone_error"):
        analysis["status"] = "clone-failed"
        return analysis
    analysis["status"] = "scanned"
    own = own_packages(repository) if repository and os.path.isdir(repository) else set()
    exit_code, seconds = read_status(directory, "kasper")
    stderr = read_text(os.path.join(directory, "kasper.stderr"))
    warnings = [line[len("kasper: warning: "):] for line in stderr.splitlines() if line.startswith("kasper: warning: ")]
    document = load_json(os.path.join(directory, "kasper.json"))
    kasper = PackageSet()
    runtimes, sources = set(), set()
    if exit_code == 124:
        kasper_status = "timeout"
    elif exit_code != 0:
        kasper_status = "error"
    elif not isinstance(document, dict) or not isinstance(document.get("components"), list):
        kasper_status = "invalid-json"
    else:
        kasper_status = "ok"
        kasper, runtimes, sources = kasper_packages(document)
        drop_own(kasper, own)
    error_lines = [line for line in stderr.splitlines() if line.strip()]
    analysis["kasper"] = {
        "status": kasper_status,
        "exit": exit_code,
        "seconds": seconds,
        "packages": len(kasper.names()),
        "exact": len(kasper.exact()),
        "images": len([key for key in kasper.names() if key[0] == "docker"]),
        "runtimes": len(runtimes),
        "warnings": warnings,
        "message": error_lines[-1][:200] if kasper_status != "ok" and error_lines else "",
    }
    syft_info, syft = scanner_result(directory, "syft", syft_packages, own)
    osv_info, osv = scanner_result(directory, "osv", osv_packages, own)
    analysis["syft"], analysis["osv"] = syft_info, osv_info
    available = [packages for packages in (syft, osv) if packages is not None]
    analysis["reference_available"] = bool(available)
    reference = PackageSet()
    for packages in available:
        reference.merge(packages)
    analysis["own_packages"] = len(own)
    analysis["reference_packages"] = len(reference.names())
    analysis["scopes"] = {scope: counts(reference, kasper, scope) for scope, _ in SCOPES}
    analysis["per_scanner"] = {}
    for tool, packages in (("syft", syft), ("osv", osv)):
        if packages is not None:
            analysis["per_scanner"][tool] = counts(packages, kasper, "all")
    if syft is not None and osv is not None:
        analysis["scanner_agreement"] = {"both": len(syft.names() & osv.names()), "either": len(syft.names() | osv.names())}
    ecosystems = {}
    reference_names, kasper_names = reference.names(), kasper.names()
    reference_exact, kasper_exact = reference.exact(), kasper.exact()
    for ecosystem in sorted({key[0] for key in reference_names | kasper_names}):
        own_reference_names = {key for key in reference_names if key[0] == ecosystem}
        own_kasper_names = {key for key in kasper_names if key[0] == ecosystem}
        own_reference_exact = {key for key in reference_exact if key[0] == ecosystem}
        ecosystems[ecosystem] = {
            "reference_names": len(own_reference_names),
            "matched_names": len(own_reference_names & own_kasper_names),
            "reference_exact": len(own_reference_exact),
            "matched_exact": len(own_reference_exact & kasper_exact),
            "kasper_names": len(own_kasper_names),
            "only_kasper_names": len(own_kasper_names - own_reference_names),
        }
    analysis["ecosystems"] = ecosystems
    analysis["missed_examples"] = [f"{key[0]} {key[1]}@{','.join(sorted(reference.versions[key]))}" for key in sorted(reference_names - kasper_names)][:30]
    analysis["version_mismatch_examples"] = [
        f"{key[0]} {key[1]}: reference {','.join(sorted(reference.versions[key] - {''}))}, Kasper {','.join(sorted(kasper.versions[key] - {''})) or 'no version'}"
        for key in sorted(reference_names & kasper_names)
        if (reference.versions[key] - {""}) - kasper.versions[key]
    ][:30]
    analysis["only_kasper_examples"] = [f"{key[0]} {key[1]}@{','.join(sorted(kasper.versions[key]))}" for key in sorted(kasper_names - reference_names)][:30]
    analysis["only_kasper"] = {"names": len(kasper_names - reference_names), "exact": len(kasper_exact - reference_exact)}
    by_file = collections.defaultdict(lambda: [set(), set()])
    for key, locations in reference.locations.items():
        for location in locations:
            by_file[location][0].add(key)
            if key not in kasper_names:
                by_file[location][1].add(key)
    analysis["files"] = [
        {"path": path, "packages": len(found), "missed": len(missed), "kasper_source": path in sources, "ecosystems": sorted({key[0] for key in found})}
        for path, (found, missed) in sorted(by_file.items())
        if path
    ]
    return analysis


def percent(part, whole):
    return f"{100 * part / whole:.1f}%" if whole else "n/a"


def ratio(part, whole):
    return part / whole if whole else None


def mean(values):
    values = [value for value in values if value is not None]
    return sum(values) / len(values) if values else None


def show(value):
    return "n/a" if value is None else f"{100 * value:.1f}%"


def quantile(values, fraction):
    if not values:
        return None
    ordered = sorted(values)
    index = max(0, min(len(ordered) - 1, int(-(-fraction * len(ordered) // 1)) - 1))
    return ordered[index]


def seconds_text(value):
    return "n/a" if value is None else f"{value:.1f}s"


def file_kind(path):
    base = path.rsplit("/", 1)[-1]
    if re.match(r"^(.*/)?\.github/workflows/[^/]+\.ya?ml$", path):
        return ".github/workflows/*.yml"
    if base in ("action.yml", "action.yaml"):
        return "action.yml"
    if re.match(r"^(.*[-_])?requirements.*\.(txt|in)$", base):
        return "requirements*.txt"
    lower = base.lower()
    for extension in GENERIC_EXTENSIONS:
        if lower.endswith(extension):
            return "*" + extension
    if "." not in base and not base.startswith((".", "Gemfile", "Pipfile", "Dockerfile", "Containerfile", "Podfile", "Cartfile", "Brewfile")):
        return "binary or extension-less file"
    return base


def coverage_estimate(text):
    useful = re.search(r"\*\*Roughly ([^*]+?)\*\*", text)
    complete = re.search(r"around \*\*([^*]+?)\*\*", text)
    return (useful.group(1) if useful else None, complete.group(1) if complete else None)


def markdown_table(header, rows):
    lines = ["| " + " | ".join(header) + " |", "|" + "|".join("---" for _ in header) + "|"]
    lines += ["| " + " | ".join(str(cell).replace("|", "\\|") for cell in row) + " |" for row in rows]
    return "\n".join(lines)


def is_complete(analysis, scope, kind):
    numbers = analysis["scopes"][scope]
    reference = numbers[f"reference_{kind}"]
    return reference > 0 and numbers[f"matched_{kind}"] >= 0.95 * reference


def recall_values(analyses, scope, kind):
    values, part, whole = [], 0, 0
    for analysis in analyses:
        numbers = analysis["scopes"][scope]
        reference, matched = numbers[f"reference_{kind}"], numbers[f"matched_{kind}"]
        part += matched
        whole += reference
        if reference:
            values.append(matched / reference)
    return mean(values), ratio(part, whole), len(values), whole


def report(run_directory, output, coverage_text):
    meta = read_pairs(os.path.join(run_directory, "meta.tsv"))
    sample_meta = load_json(os.path.join(run_directory, "sample.json")) or {}
    rows = [line.split("\t") for line in read_text(os.path.join(run_directory, "sample.tsv")).splitlines() if line]
    sampled = [row for row in rows if row[0] == "sample"]
    skipped = [row for row in rows if row[0] != "sample"]
    analyses = []
    for row in sampled:
        directory = os.path.join(run_directory, "repos", row[1].replace("/", "__"))
        analysis = load_json(os.path.join(directory, "analysis.json"))
        if analysis is None:
            analysis = {"meta": {"full_name": row[1], "html_url": row[9], "language": row[6], "stars": row[5], "size_kb": row[4]}, "status": "not-run"}
        analysis["meta"].setdefault("full_name", row[1])
        analyses.append(analysis)
    scanned = [a for a in analyses if a["status"] == "scanned"]
    with_reference = [a for a in scanned if a["reference_available"]]
    reference_found = [a for a in with_reference if a["reference_packages"] > 0]
    reference_empty = [a for a in with_reference if a["reference_packages"] == 0]
    kasper_found = [a for a in reference_found if a["kasper"]["packages"] > 0]
    complete = {(scope, kind): [a for a in reference_found if is_complete(a, scope, kind)] for scope in ("code", "supported") for kind in ("exact", "names")}
    code_found = [a for a in reference_found if a["scopes"]["code"]["reference_names"]]
    supported_found = [a for a in reference_found if a["scopes"]["supported"]["reference_names"]]
    code_kasper_found = [a for a in code_found if a["kasper"]["packages"] > 0]
    runtimes = [a["kasper"]["seconds"] for a in scanned if a["kasper"]["seconds"] is not None and a["kasper"]["status"] != "timeout"]
    script_problems = [a for a in scanned if a["kasper"]["status"] != "ok"]
    scanner_problems = [(a, tool) for a in scanned for tool in ("syft", "osv") if a[tool]["status"] != "ok"]
    clone_failures = [a for a in analyses if a["status"] in ("clone-failed", "not-run")]
    useful_estimate, complete_estimate = coverage_estimate(coverage_text)
    recall = {(scope, kind): recall_values(reference_found, scope, kind) for scope, _ in SCOPES for kind in ("exact", "names")}

    def recall_text(scope):
        exact, names = recall[(scope, "exact")], recall[(scope, "names")]
        return f"exact {show(exact[0])} / {show(exact[1])}, by name {show(names[0])} / {show(names[1])}"

    def complete_text(scope, whole):
        exact, names = len(complete[(scope, "exact")]), len(complete[(scope, "names")])
        return f"{exact} of {len(whole)} ({percent(exact, len(whole))}) with the exact version, {names} ({percent(names, len(whole))}) by name"

    out = []
    out.append(f"# Kasper hook sample test: {len(sampled)} random repositories, seed {meta.get('seed', '?')}")
    out.append("")
    out.append(f"- Date: {meta.get('started', '?')} (population snapshot {sample_meta.get('snapshot', '?')})")
    out.append(f"- Rerun: `just hook-sample {meta.get('count', '?')} {meta.get('seed', '?')}` (same sample while the search cache for the snapshot day exists)")
    out.append(f"- Population: {sample_meta.get('population', '?')} repositories matching `{sample_meta.get('query', '?')}`, not forks; sampled uniformly, size cap {sample_meta.get('max_size_mb', '?')} MB")
    out.append(f"- GitHub search: {'authenticated' if sample_meta.get('authenticated') else 'unauthenticated'}, {sample_meta.get('requests', '?')} requests, {sample_meta.get('cache_hits', '?')} cache hits")
    out.append(f"- Script: `hook/v1/script.sh` at {meta.get('script_sha', '?')}{meta.get('script_dirty', '')}; harness at {meta.get('harness_sha', '?')}")
    out.append(f"- References: Syft {meta.get('syft_version', '?')} (`{meta.get('syft_image', '?')}`), osv-scanner {meta.get('osv_version', '?')} (`{meta.get('osv_image', '?')}`), both offline")
    out.append(f"- Host: {meta.get('host', '?')}; script timeout {meta.get('script_timeout', '?')}s, scanner timeout {meta.get('scanner_timeout', '?')}s")
    out.append("")
    out.append("## Summary")
    out.append("")
    out.append(f"- **Sampled:** {len(sampled)} repositories; {len(scanned)} scanned, {len(clone_failures)} not cloned, {len([r for r in skipped if r[0] == 'too-large'])} drawn but skipped as too large.")
    code_matched = [a for a in code_found if a["scopes"]["code"]["matched_names"] > 0]
    code_empty = [a for a in with_reference if not a["scopes"]["code"]["reference_names"]]
    code_kasper_only = [a for a in code_empty if a["kasper"]["packages"] > 0]
    out.append(f"- **Applicability:** the references found packages other than GitHub Actions in {len(code_found)} of {len(with_reference)} repositories. Kasper found at least one package in **{len(code_kasper_found)} of {len(code_found)} ({percent(len(code_kasper_found), len(code_found))})** of those, and at least one of the same packages in {len(code_matched)} ({percent(len(code_matched), len(code_found))}). Counting GitHub Actions, the references found packages in {len(reference_found)} repositories and Kasper in {len(kasper_found)} of them ({percent(len(kasper_found), len(reference_found))}).")
    out.append(f"- **No reference packages** (other than GitHub Actions): {len(code_empty)} repositories ({percent(len(code_empty), len(with_reference))}); Kasper still found packages or images in {len(code_kasper_only)} of them. With nothing at all, not even GitHub Actions: {len(reference_empty)}.")
    out.append(f"- **Recall** (mean per repository / pooled over all packages): every ecosystem {recall_text('all')}; without GitHub Actions {recall_text('code')}; ecosystems Kasper supports {recall_text('supported')}.")
    out.append(f"- **Complete scans** (Kasper finds at least 95% of the reference packages; repositories with reference packages in that scope): without GitHub Actions {complete_text('code', code_found)}; ecosystems Kasper supports {complete_text('supported', supported_found)}.")
    out.append(f"- **coverage.md estimate:** {useful_estimate or 'not found'} useful, {complete_estimate or 'not found'} complete. Measured here, without GitHub Actions: {percent(len(code_kasper_found), len(code_found))} useful (Kasper finds at least one package where the references find non-CI packages), {percent(len(complete[('code', 'exact')]), len(code_found))} complete with exact versions, {percent(len(complete[('code', 'names')]), len(code_found))} by name.")
    out.append(f"- **Script runtime:** p50 {seconds_text(quantile(runtimes, 0.5))}, p95 {seconds_text(quantile(runtimes, 0.95))}, max {seconds_text(max(runtimes) if runtimes else None)}; {len(script_problems)} errors or timeouts.")
    out.append(f"- **Reference failures:** {len(scanner_problems)} scanner runs failed or timed out; those repositories are compared with the other scanner only.")
    out.append("")
    out.append("Definitions: a package is `(ecosystem, name, version)` with ecosystem-specific name normalisation. *Exact* recall counts reference packages with a version that Kasper reports with the same version; *by name* counts reference `(ecosystem, name)` pairs Kasper reports with any or no version. The reference is the union of Syft and osv-scanner. *Supported* means npm, PyPI, Maven, Go, crates.io, Packagist, RubyGems, NuGet, SwiftURL, Pub, GitHub Actions and container images; *in scope* additionally drops packages found only under directories Kasper ignores by design (`node_modules`, `vendor`, `third_party`, `testdata`, `test/fixtures`, ...). *Without GitHub Actions* drops the `uses:` references of workflows and `action.yml` files, which dominate the package counts of small repositories; GitHub Actions are named `owner/repo` in lowercase, and a reference version counts only when it is a full version (`v4.1.2`), because Kasper reports moving tags (`v4`), branches and bare commit shas without a version (it takes the version of a sha pin from its `# v4.1.2` comment, which the references don't read). The repository's own packages (names declared in its `package.json`, `pyproject.toml`, `setup.cfg`, `Cargo.toml`, `composer.json`, `go.mod`, `pubspec.yaml` and gemspecs) and path-like names (npm workspace links, Go `replace` targets such as `../api`) are dropped from all three sides. osv-scanner reports the lower bound of a requirements range (`foo>=1.2`) as the version, while Kasper reports ranged requirements without a version, so they match by name but some PyPI exact misses are a reference quirk. Runtimes (`kind: runtime`) are left out of the comparison. Packages only Kasper reports are not errors: the references miss things too.")
    out.append("")
    out.append("## Recall")
    out.append("")
    recall_rows = []
    for scope, label in SCOPES:
        exact = recall_values(reference_found, scope, "exact")
        names = recall_values(reference_found, scope, "names")
        recall_rows.append([f"{scope} ({label})", names[3], show(names[0]), show(names[1]), exact[3], show(exact[0]), show(exact[1])])
    out.append(markdown_table(["Scope", "Reference names", "By name, mean", "By name, pooled", "Reference name@version pairs", "Exact, mean", "Exact, pooled"], recall_rows))
    out.append("")
    out.append("## Overlap with each scanner")
    out.append("")
    scanner_rows = []
    for tool, label in (("syft", "Syft"), ("osv", "osv-scanner")):
        own = [a for a in reference_found if tool in a.get("per_scanner", {})]
        names_part = sum(a["per_scanner"][tool]["matched_names"] for a in own)
        names_whole = sum(a["per_scanner"][tool]["reference_names"] for a in own)
        exact_part = sum(a["per_scanner"][tool]["matched_exact"] for a in own)
        exact_whole = sum(a["per_scanner"][tool]["reference_exact"] for a in own)
        with_packages = len([a for a in own if a["per_scanner"][tool]["reference_names"]])
        scanner_rows.append([label, len([a for a in scanned if a[tool]["status"] == "ok"]), with_packages, names_whole, f"{names_part} ({percent(names_part, names_whole)})", exact_whole, f"{exact_part} ({percent(exact_part, exact_whole)})"])
    out.append(markdown_table(["Scanner", "Ran in repos", "Found packages in", "Packages", "Kasper has by name", "Versioned", "Kasper has exact"], scanner_rows))
    both = sum(a.get("scanner_agreement", {}).get("both", 0) for a in reference_found)
    either = sum(a.get("scanner_agreement", {}).get("either", 0) for a in reference_found)
    out.append("")
    out.append(f"The two scanners agree on {both} of {either} package names ({percent(both, either)}) in repositories where both ran.")
    out.append("")
    out.append("## Per ecosystem")
    out.append("")
    totals = collections.defaultdict(lambda: collections.Counter())
    for analysis in scanned:
        for ecosystem, numbers in analysis.get("ecosystems", {}).items():
            totals[ecosystem].update(numbers)
            if numbers["reference_names"]:
                totals[ecosystem]["repos"] += 1
            if numbers["kasper_names"]:
                totals[ecosystem]["kasper_repos"] += 1
    ecosystem_rows = []
    for ecosystem, numbers in sorted(totals.items(), key=lambda item: (-item[1]["reference_names"], -item[1]["kasper_names"], item[0])):
        ecosystem_rows.append([
            ecosystem + ("" if ecosystem in KASPER_ECOSYSTEMS else " (unsupported)"),
            numbers["repos"],
            numbers["reference_names"],
            numbers["matched_names"],
            percent(numbers["matched_names"], numbers["reference_names"]),
            numbers["reference_exact"],
            numbers["matched_exact"],
            percent(numbers["matched_exact"], numbers["reference_exact"]),
            numbers["kasper_repos"],
            numbers["only_kasper_names"],
        ])
    out.append(markdown_table(["Ecosystem", "Repos (reference)", "Reference names", "Matched", "Recall by name", "Reference exact", "Matched", "Exact recall", "Repos (Kasper)", "Only in Kasper"], ecosystem_rows))
    only_names = sum(a.get("only_kasper", {}).get("names", 0) for a in scanned)
    only_exact = sum(a.get("only_kasper", {}).get("exact", 0) for a in scanned)
    runtime_count = sum(a["kasper"]["runtimes"] for a in scanned)
    out.append("")
    out.append(f"Only in Kasper: {only_names} package names ({only_exact} exact packages) that neither reference reported, plus {runtime_count} runtimes, which the references do not report at all.")
    out.append("")
    out.append("## Files the references parsed that Kasper does not")
    out.append("")
    out.append("Reference files no Kasper technology names as its source, grouped by file name. Missed packages are reference packages from these files that Kasper did not report at all.")
    out.append("")
    kinds = collections.defaultdict(lambda: {"repos": set(), "files": 0, "packages": 0, "missed": 0, "ecosystems": collections.Counter(), "excluded": 0})
    for analysis in scanned:
        for entry in analysis.get("files", []):
            if entry["kasper_source"]:
                continue
            kind = kinds[file_kind(entry["path"])]
            kind["repos"].add(analysis["meta"]["full_name"])
            kind["files"] += 1
            kind["packages"] += entry["packages"]
            kind["missed"] += entry["missed"]
            kind["excluded"] += 1 if excluded_by_design(entry["path"]) else 0
            kind["ecosystems"].update(entry["ecosystems"])
    kind_rows = []
    for name, kind in sorted(kinds.items(), key=lambda item: (-len(item[1]["repos"]), -item[1]["missed"], item[0]))[:30]:
        kind_rows.append([f"`{name}`", len(kind["repos"]), kind["files"], kind["excluded"], kind["packages"], kind["missed"], ", ".join(e for e, _ in kind["ecosystems"].most_common(3))])
    out.append(markdown_table(["File", "Repos", "Files", "Of these in excluded dirs", "Reference packages", "Missed by Kasper", "Ecosystems"], kind_rows) if kind_rows else "None.")
    out.append("")
    out.append("## Script runtime and errors")
    out.append("")
    out.append(f"p50 {seconds_text(quantile(runtimes, 0.5))}, p95 {seconds_text(quantile(runtimes, 0.95))}, max {seconds_text(max(runtimes) if runtimes else None)} over {len(runtimes)} runs.")
    out.append("")
    slowest = sorted([a for a in scanned if a["kasper"]["seconds"] is not None], key=lambda a: -a["kasper"]["seconds"])[:5]
    out.append(markdown_table(["Slowest repositories", "Seconds", "Kasper packages", "Status"], [[a["meta"]["full_name"], seconds_text(a["kasper"]["seconds"]), a["kasper"]["packages"], a["kasper"]["status"]] for a in slowest]) if slowest else "No runs.")
    out.append("")
    if script_problems:
        out.append(markdown_table(["Script problem", "Status", "Exit", "Last message"], [[a["meta"]["full_name"], a["kasper"]["status"], a["kasper"]["exit"], a["kasper"]["message"]] for a in script_problems]))
    else:
        out.append("No script errors or timeouts.")
    warning_repos = [a for a in scanned if a["kasper"]["warnings"]]
    out.append("")
    out.append(f"{sum(len(a['kasper']['warnings']) for a in warning_repos)} script warnings in {len(warning_repos)} repositories (listed in the appendix).")
    out.append("")
    out.append("## Skipped and failed")
    out.append("")
    problem_rows = [[r[1], "too large" if r[0] == "too-large" else r[0], f"{int(r[4]) // 1024} MB"] for r in skipped]
    problem_rows += [[a["meta"]["full_name"], "clone failed" if a["status"] == "clone-failed" else "not run", a["meta"].get("clone_error", "")] for a in clone_failures]
    problem_rows += [[a["meta"]["full_name"], f"{tool} {a[tool]['status']} (exit {a[tool]['exit']})", a[tool].get("message", "")] for a, tool in scanner_problems]
    out.append(markdown_table(["Repository", "Problem", "Detail"], problem_rows) if problem_rows else "Nothing skipped or failed.")
    out.append("")
    out.append("## Appendix: repositories")
    out.append("")
    appendix_rows = []
    for analysis in analyses:
        repo_meta = analysis["meta"]
        sha = repo_meta.get("sha", "")
        link = f"[{repo_meta['full_name']}]({repo_meta.get('html_url', '')}/tree/{sha})" if sha else repo_meta["full_name"]
        if analysis["status"] != "scanned":
            appendix_rows.append([link, repo_meta.get("language", ""), repo_meta.get("stars", ""), "", "", "", "", "", "", analysis["status"]])
            continue
        numbers = analysis["scopes"]["code"]
        actions = analysis.get("ecosystems", {}).get("GitHub Actions", {}).get("reference_names", 0)
        reference_text = f"{analysis['reference_packages']} ({analysis['syft'].get('packages', '-')}/{analysis['osv'].get('packages', '-')})"
        notes = [f"script {analysis['kasper']['status']}"] if analysis["kasper"]["status"] != "ok" else []
        notes += [f"{tool} {analysis[tool]['status']}" for tool in ("syft", "osv") if analysis[tool]["status"] != "ok"]
        if analysis["kasper"]["warnings"]:
            notes.append(f"{len(analysis['kasper']['warnings'])} warnings")
        appendix_rows.append([
            link,
            repo_meta.get("language", ""),
            repo_meta.get("stars", ""),
            reference_text,
            actions,
            analysis["kasper"]["packages"],
            show(ratio(numbers["matched_names"], numbers["reference_names"])),
            show(ratio(numbers["matched_exact"], numbers["reference_exact"])),
            seconds_text(analysis["kasper"]["seconds"]),
            ", ".join(notes),
        ])
    out.append("\\* recall without GitHub Actions; n/a when the references found nothing else.")
    out.append("")
    out.append(markdown_table(["Repository (at scanned commit)", "Language", "Stars", "Reference (Syft/osv)", "Of these GitHub Actions", "Kasper", "Recall by name*", "Exact*", "Runtime", "Notes"], appendix_rows))
    out.append("")
    details = []
    for analysis in scanned:
        missed = sorted([entry for entry in analysis.get("files", []) if not entry["kasper_source"] and entry["missed"]], key=lambda entry: -entry["missed"])[:5]
        warnings = analysis["kasper"]["warnings"][:5]
        examples = [example for example in analysis.get("missed_examples", []) if not example.startswith("GitHub Actions ")][:8]
        if not missed and not warnings and not examples:
            continue
        details.append(f"- **{analysis['meta']['full_name']}** ({analysis['meta'].get('sha', '')[:12]})")
        for entry in missed:
            details.append(f"  - not parsed: `{entry['path']}` ({entry['missed']} missed packages, {', '.join(entry['ecosystems'])})")
        if examples:
            details.append(f"  - missed packages (first {len(examples)}, without GitHub Actions): " + ", ".join(f"`{example}`" for example in examples))
        for warning in warnings:
            details.append(f"  - warning: {warning[:200]}")
        if len(analysis["kasper"]["warnings"]) > 5:
            details.append(f"  - ... {len(analysis['kasper']['warnings']) - 5} more warnings")
    if details:
        out.append("### Unparsed files and warnings per repository")
        out.append("")
        out.extend(details)
        out.append("")
    with open(output, "w", encoding="utf-8") as handle:
        handle.write("\n".join(out))
    print(f"applicability {percent(len(code_kasper_found), len(code_found))}; recall without GitHub Actions: {recall_text('code')}")


def summary_line(analysis):
    if analysis["status"] != "scanned":
        return analysis["status"]
    numbers = analysis["scopes"]["code"]
    actions = analysis.get("ecosystems", {}).get("GitHub Actions", {}).get("reference_names", 0)
    return (
        f"reference {analysis['reference_packages']} (syft {analysis['syft'].get('packages', analysis['syft']['status'])}, osv {analysis['osv'].get('packages', analysis['osv']['status'])}, {actions} GitHub Actions), "
        f"kasper {analysis['kasper']['packages']} ({analysis['kasper']['status']}, {seconds_text(analysis['kasper']['seconds'])}); "
        f"recall without GitHub Actions by name {show(ratio(numbers['matched_names'], numbers['reference_names']))}, exact {show(ratio(numbers['matched_exact'], numbers['reference_exact']))}"
    )


def main():
    if len(sys.argv) in (3, 4) and sys.argv[1] == "repo":
        analysis = analyse_repository(sys.argv[2], sys.argv[3] if len(sys.argv) == 4 else None)
        with open(os.path.join(sys.argv[2], "analysis.json"), "w", encoding="utf-8") as handle:
            json.dump(analysis, handle, indent=1)
        print(summary_line(analysis))
    elif len(sys.argv) == 5 and sys.argv[1] == "report":
        report(sys.argv[2], sys.argv[3], read_text(sys.argv[4]))
    else:
        print("usage: analyse.py repo <dir> [<checkout>] | report <run dir> <output.md> <coverage.md>", file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
