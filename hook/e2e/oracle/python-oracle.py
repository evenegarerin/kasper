"""Python project oracle for the Kasper hook e2e test.

    python python-oracle.py python <repo dir> <path>...
    python python-oracle.py pipenv <repo dir> <Pipfile.lock path>...

The python mode reads every pyproject.toml, Pipfile, setup.cfg, setup.py,
.python-version, runtime.txt, poetry.lock, uv.lock and pdm.lock of the
repository together (the hook scans them in one pass, because a lockfile's
direct dependencies come from the pyproject.toml beside it); the pipenv mode
reads Pipfile.lock files and the Pipfile beside each. Parsers: tomllib for
TOML, json for Pipfile.lock, configparser plus setuptools' list rules for
setup.cfg, ast for setup.py, packaging for PEP 508 requirements, PEP 440
versions and specifier exactness. Records (tab-separated):

    node  package  PyPI     <PEP 503 name>  <version or empty>  <direct>  <source>
    node  runtime  runtime  python          <version>           (empty)   <source>
    edge  PyPI  <name>@<version>  <name>@<version>  <source>

Declarations (all direct):
- pyproject.toml: [project] dependencies and optional-dependencies,
  [dependency-groups], [tool.uv] dev-dependencies, [tool.pdm.dev-dependencies]
  (PEP 508 strings: a version only for exactly one `==` clause without a
  wildcard or one `===` clause, URL requirements skipped), and
  [tool.poetry] dependencies, dev-dependencies and group.*.dependencies
  (Poetry constraints: a bare version, `=` or `==` is exact, anything else a
  range; git/path/url/file dependencies skipped). The project's own name and
  [tool.uv.sources] entries with workspace/path/git/url are skipped.
- Pipfile: every top-level table but source, requires, pipenv and scripts;
  "*" and ranges have no version, a single `==`/`===` is exact; entries with
  git/path/file/hg/svn/bzr skipped.
- setup.cfg: [options] install_requires and [options.extras_require].
- setup.py: install_requires / extras_require keyword arguments and
  assignments whose value is a literal list or tuple of plain strings (or a
  dict of those for extras_require); anything computed is skipped.

Lockfiles: every registry package with its exact version, with edges to the
locked packages its entry depends on (uv: matched by version when the entry
names one). Local projects (poetry directory sources, pdm path/editable, uv
editable/virtual/directory sources) are not packages; their dependencies are
direct, as is anything declared by a pyproject.toml, setup.cfg or setup.py in
the lockfile's directory. Direct is unknown (empty) for poetry.lock and
pdm.lock without a valid pyproject.toml beside them. Git, URL and file
packages are skipped. Pipfile.lock: packages with an exact `==`/`===`
version, direct when the Pipfile beside it declares them, unknown without a
valid Pipfile.

Runtime python (only exact versions made of digits and dots): requires-python
with a single exact clause, the Poetry python constraint when exact, Pipfile
[requires] python_full_version (else python_version), the first line of
.python-version, runtime.txt's python-<version>.

Files the parsers reject are reported on stderr and contribute nothing.
"""

import ast
import configparser
import json
import os
import posixpath
import re
import sys
import tomllib

from packaging.requirements import InvalidRequirement, Requirement
from packaging.specifiers import InvalidSpecifier, SpecifierSet
from packaging.utils import canonicalize_name
from packaging.version import InvalidVersion, Version

RUNTIME_VERSION = re.compile(r"^[0-9]+(\.[0-9]+)*$")
LOCAL_UV_SOURCE = ("workspace", "path", "git", "url")
LOCAL_POETRY_DEPENDENCY = ("git", "path", "url", "file")
LOCAL_PIPFILE_ENTRY = ("git", "path", "file", "hg", "svn", "bzr")
LOCAL_PIPFILE_LOCK_ENTRY = LOCAL_PIPFILE_ENTRY + ("editable",)
PIPFILE_NON_CATEGORIES = ("source", "requires", "pipenv", "scripts")

records = []


def warn(path, message):
    print(f"python oracle: {path}: {message}", file=sys.stderr)


def package(name, version, direct, source):
    records.append(f"node\tpackage\tPyPI\t{name}\t{version}\t{direct}\t{source}")


def runtime(version, source):
    if isinstance(version, str) and RUNTIME_VERSION.match(version):
        records.append(f"node\truntime\truntime\tpython\t{version}\t\t{source}")


def edge(parent, child, source):
    records.append(f"edge\tPyPI\t{parent[0]}@{parent[1]}\t{child[0]}@{child[1]}\t{source}")


def directory_of(path):
    directory = posixpath.dirname(path)
    return directory + "/" if directory else ""


def exact_version_of(specifier_text):
    specifiers = list(SpecifierSet(specifier_text))
    if len(specifiers) != 1:
        return ""
    operator, version = specifiers[0].operator, specifiers[0].version
    if operator == "===" or (operator == "==" and not version.endswith(".*")):
        return version
    return ""


def parse_requirement(text):
    try:
        requirement = Requirement(text)
    except InvalidRequirement:
        return None
    if requirement.url:
        return None
    return canonicalize_name(requirement.name), exact_version_of(str(requirement.specifier))


def poetry_exact_version(constraint):
    if not isinstance(constraint, str):
        return ""
    constraint = constraint.strip()
    if constraint.startswith("=="):
        constraint = constraint[2:]
    elif constraint.startswith("="):
        constraint = constraint[1:]
    constraint = constraint.strip()
    try:
        Version(constraint)
    except InvalidVersion:
        return ""
    return constraint


def pipfile_exact_version(specifier):
    if not isinstance(specifier, str) or specifier.strip() == "*":
        return ""
    try:
        return exact_version_of(specifier)
    except InvalidSpecifier:
        return ""


def read_toml(repo, path):
    try:
        with open(os.path.join(repo, path), "rb") as toml_file:
            return tomllib.load(toml_file)
    except (tomllib.TOMLDecodeError, UnicodeDecodeError, OSError) as error:
        warn(path, f"invalid TOML: {error}")
        return None


def pipfile_declarations(document):
    declared = []
    for category, entries in document.items():
        if category in PIPFILE_NON_CATEGORIES or not isinstance(entries, dict):
            continue
        for key, value in entries.items():
            if isinstance(value, str):
                version = pipfile_exact_version(value)
            elif isinstance(value, dict) and not any(local in value for local in LOCAL_PIPFILE_ENTRY):
                version = pipfile_exact_version(value.get("version"))
            else:
                continue
            declared.append((canonicalize_name(key), version))
    return declared


class PythonProjects:
    def __init__(self, repo):
        self.repo = repo
        self.declared_in_directory = set()
        self.pyproject_directories = set()

    def declare(self, path, name, version, skipped_names=()):
        if name == "" or name in skipped_names:
            return
        self.declared_in_directory.add((directory_of(path), name))
        package(name, version, "true", path)

    def declare_requirements(self, path, texts, skipped_names=()):
        if not isinstance(texts, list):
            return
        for text in texts:
            if isinstance(text, str):
                parsed = parse_requirement(text)
                if parsed is not None:
                    self.declare(path, *parsed, skipped_names)

    def declare_requirement_tables(self, path, table, skipped_names):
        if isinstance(table, dict):
            for texts in table.values():
                self.declare_requirements(path, texts, skipped_names)

    def read_pyproject(self, path):
        document = read_toml(self.repo, path)
        if document is None:
            return
        self.pyproject_directories.add(directory_of(path))
        project = table_at(document, "project")
        tool = table_at(document, "tool")
        poetry = table_at(tool, "poetry")
        uv = table_at(tool, "uv")
        name = project.get("name") if isinstance(project.get("name"), str) else ""
        if name == "":
            name = poetry.get("name") if isinstance(poetry.get("name"), str) else ""
        skipped = {canonicalize_name(name)} | local_uv_sources(table_at(uv, "sources"))
        self.declare_requirements(path, project.get("dependencies"), skipped)
        self.declare_requirement_tables(path, project.get("optional-dependencies"), skipped)
        self.declare_requirement_tables(path, document.get("dependency-groups"), skipped)
        self.declare_requirements(path, uv.get("dev-dependencies"), skipped)
        self.declare_requirement_tables(path, table_at(tool, "pdm").get("dev-dependencies"), skipped)
        self.declare_poetry_table(path, poetry.get("dependencies"), skipped)
        self.declare_poetry_table(path, poetry.get("dev-dependencies"), skipped)
        for group in table_at(poetry, "group").values():
            if isinstance(group, dict):
                self.declare_poetry_table(path, group.get("dependencies"), skipped)
        requires_python = project.get("requires-python")
        if isinstance(requires_python, str):
            try:
                runtime(exact_version_of(requires_python), path)
            except InvalidSpecifier:
                pass

    def declare_poetry_table(self, path, table, skipped):
        if not isinstance(table, dict):
            return
        for key, value in table.items():
            if key.lower() == "python":
                if isinstance(value, str):
                    runtime(poetry_exact_version(value), path)
                continue
            name = canonicalize_name(key)
            if isinstance(value, str):
                self.declare(path, name, poetry_exact_version(value), skipped)
            elif isinstance(value, dict):
                if not any(local in value for local in LOCAL_POETRY_DEPENDENCY):
                    self.declare(path, name, poetry_exact_version(value.get("version")), skipped)
            elif isinstance(value, list):
                if any(not (isinstance(element, dict) and any(local in element for local in LOCAL_POETRY_DEPENDENCY)) for element in value):
                    self.declare(path, name, "", skipped)

    def read_pipfile(self, path):
        document = read_toml(self.repo, path)
        if document is None:
            return
        for name, version in pipfile_declarations(document):
            package(name, version, "true", path)
        requires = table_at(document, "requires")
        if isinstance(requires.get("python_full_version"), str):
            runtime(requires["python_full_version"], path)
        else:
            runtime(requires.get("python_version"), path)

    def read_setup_cfg(self, path):
        parser = configparser.ConfigParser(
            strict=True, interpolation=None, default_section="\0", comment_prefixes=("#", ";"), inline_comment_prefixes=None
        )
        parser.optionxform = str
        try:
            with open(os.path.join(self.repo, path), encoding="utf-8") as cfg_file:
                parser.read_file(cfg_file)
        except (configparser.Error, UnicodeDecodeError) as error:
            warn(path, f"invalid setup.cfg: {error}")
            return
        if parser.has_section("options"):
            for option, value in parser.items("options"):
                if option.lower().replace("-", "_") == "install_requires":
                    self.declare_requirements(path, setuptools_requirement_list(value))
        if parser.has_section("options.extras_require"):
            for _, value in parser.items("options.extras_require"):
                self.declare_requirements(path, setuptools_requirement_list(value))

    def read_setup_py(self, path):
        try:
            with open(os.path.join(self.repo, path), "rb") as setup_file:
                tree = ast.parse(setup_file.read(), path)
        except (SyntaxError, ValueError) as error:
            warn(path, f"invalid Python: {error}")
            return
        for node in ast.walk(tree):
            if isinstance(node, ast.keyword) and node.arg is not None:
                self.declare_setup_value(path, node.arg, node.value)
            elif isinstance(node, ast.Assign):
                for target in node.targets:
                    if isinstance(target, ast.Name):
                        self.declare_setup_value(path, target.id, node.value)

    def declare_setup_value(self, path, name, value):
        if name == "install_requires":
            self.declare_requirements(path, literal_strings(value))
        elif name == "extras_require" and isinstance(value, ast.Dict):
            for key, extra in zip(value.keys, value.values):
                if isinstance(key, ast.Constant) and isinstance(key.value, str):
                    self.declare_requirements(path, literal_strings(extra))

    def read_python_version(self, path):
        with open(os.path.join(self.repo, path), encoding="utf-8", errors="replace") as version_file:
            for line in version_file.read().splitlines():
                line = line.strip()
                if line and not line.startswith("#"):
                    runtime(line, path)
                    return

    def read_runtime_txt(self, path):
        with open(os.path.join(self.repo, path), encoding="utf-8", errors="replace") as runtime_file:
            lines = runtime_file.read().splitlines()
        line = lines[0].strip() if lines else ""
        if line.startswith("python-"):
            runtime(line[len("python-"):], path)

    def read_lockfile(self, path):
        document = read_toml(self.repo, path)
        if document is None:
            return
        kind = posixpath.basename(path)
        if kind == "poetry.lock":
            entries = poetry_lock_entries(document)
        elif kind == "pdm.lock":
            entries = pdm_lock_entries(document)
        elif kind == "uv.lock":
            entries = uv_lock_entries(document)
        else:
            entries = pylock_entries(path, document)
            if entries is None:
                return
        direct_is_known = kind == "uv.lock" or directory_of(path) in self.pyproject_directories
        direct_names = {name for role, _, _, dependencies in entries if role == "project" for name, _ in dependencies}
        packages = [(name, version) for role, name, version, _ in entries if role == "package"]
        for role, name, version, dependencies in entries:
            if role != "package":
                continue
            direct = ""
            if direct_is_known:
                is_direct = name in direct_names or (directory_of(path), name) in self.declared_in_directory
                direct = "true" if is_direct else "false"
            package(name, version, direct, path)
            for dependency_name, dependency_version in dependencies:
                for target in packages:
                    if target[0] == dependency_name and (dependency_version == "" or target[1] == dependency_version):
                        edge((name, version), target, path)


def table_at(table, key):
    value = table.get(key) if isinstance(table, dict) else None
    return value if isinstance(value, dict) else {}


def string_at(table, key):
    value = table.get(key) if isinstance(table, dict) else None
    return value if isinstance(value, str) else ""


def local_uv_sources(sources):
    local = set()
    for key, value in sources.items():
        candidates = value if isinstance(value, list) else [value]
        if any(isinstance(candidate, dict) and any(marker in candidate for marker in LOCAL_UV_SOURCE) for candidate in candidates):
            local.add(canonicalize_name(key))
    return local


def setuptools_requirement_list(value):
    items = value.splitlines() if "\n" in value else value.split(";")
    return [item.strip() for item in items if item.strip() and not item.strip().startswith("#")]


def literal_strings(value):
    if not isinstance(value, (ast.List, ast.Tuple)):
        return None
    if not all(isinstance(element, ast.Constant) and isinstance(element.value, str) for element in value.elts):
        return None
    return [element.value for element in value.elts]


def lock_entry(name, version, role, dependencies):
    name = canonicalize_name(name) if name else ""
    if role == "package" and (name == "" or version == ""):
        role = "other"
    return role, name, version, dependencies


def lock_packages(document):
    value = document.get("package")
    return [entry for entry in value if isinstance(entry, dict)] if isinstance(value, list) else []


def poetry_lock_entries(document):
    entries = []
    for entry in lock_packages(document):
        source_type = string_at(table_at(entry, "source"), "type")
        role = "package"
        if source_type == "directory":
            role = "project"
        elif source_type in ("file", "git", "url"):
            role = "other"
        dependencies = [(canonicalize_name(name), "") for name in table_at(entry, "dependencies")]
        entries.append(lock_entry(string_at(entry, "name"), string_at(entry, "version"), role, dependencies))
    return entries


PDM_DEPENDENCY_NAME = re.compile(r"^[A-Za-z0-9]([A-Za-z0-9._-]*[A-Za-z0-9])?")


def pdm_lock_entries(document):
    entries = []
    for entry in lock_packages(document):
        role = "package"
        if "path" in entry or "editable" in entry:
            role = "project"
        elif "git" in entry or "url" in entry:
            role = "other"
        dependencies = []
        if isinstance(entry.get("dependencies"), list):
            for text in entry["dependencies"]:
                match = PDM_DEPENDENCY_NAME.match(text.strip()) if isinstance(text, str) else None
                if match:
                    dependencies.append((canonicalize_name(match.group(0)), ""))
        entries.append(lock_entry(string_at(entry, "name"), string_at(entry, "version"), role, dependencies))
    return entries


def uv_dependencies(array):
    if not isinstance(array, list):
        return []
    return [
        (canonicalize_name(string_at(element, "name")), string_at(element, "version"))
        for element in array
        if isinstance(element, dict) and string_at(element, "name")
    ]


def uv_lock_entries(document):
    entries = []
    for entry in lock_packages(document):
        source = table_at(entry, "source")
        role = "package"
        if any(key in source for key in ("editable", "virtual", "directory")):
            role = "project"
        elif any(key in source for key in ("git", "url", "path")):
            role = "other"
        dependencies = uv_dependencies(entry.get("dependencies"))
        for array in table_at(entry, "optional-dependencies").values():
            dependencies += uv_dependencies(array)
        if role == "project":
            for array in table_at(entry, "dev-dependencies").values():
                dependencies += uv_dependencies(array)
        entries.append(lock_entry(string_at(entry, "name"), string_at(entry, "version"), role, dependencies))
    manifest = table_at(document, "manifest")
    dependencies = uv_dependencies(manifest.get("requirements"))
    for array in table_at(manifest, "dependency-groups").values():
        dependencies += uv_dependencies(array)
    entries.append(("project", "", "", dependencies))
    return entries


PYLOCK_FILE_NAME = re.compile(r"^pylock\.([^.]+\.)?toml$")
PYLOCK_VERSION = re.compile(r"^1(\.[0-9]+)?$")


def pylock_entries(path, document):
    lock_version = document.get("lock-version")
    if not isinstance(lock_version, str) or not PYLOCK_VERSION.match(lock_version):
        warn(path, f"unsupported lock-version {lock_version!r}")
        return None
    entries = []
    packages = document.get("packages")
    for entry in packages if isinstance(packages, list) else []:
        if not isinstance(entry, dict):
            continue
        role = "other" if any(key in entry for key in ("vcs", "directory", "archive")) else "package"
        entries.append(lock_entry(string_at(entry, "name"), string_at(entry, "version"), role, uv_dependencies(entry.get("dependencies"))))
    return entries


def python_mode(repo, paths):
    projects = PythonProjects(repo)
    readers = {
        "pyproject.toml": projects.read_pyproject,
        "Pipfile": projects.read_pipfile,
        "setup.cfg": projects.read_setup_cfg,
        "setup.py": projects.read_setup_py,
        ".python-version": projects.read_python_version,
        "runtime.txt": projects.read_runtime_txt,
    }
    for path in paths:
        reader = readers.get(posixpath.basename(path))
        if reader is not None:
            reader(path)
    for path in paths:
        if posixpath.basename(path) in ("poetry.lock", "uv.lock", "pdm.lock") or PYLOCK_FILE_NAME.match(posixpath.basename(path)):
            projects.read_lockfile(path)


def pipenv_mode(repo, paths):
    for path in paths:
        try:
            with open(os.path.join(repo, path), "rb") as lock_file:
                document = json.load(lock_file)
        except (ValueError, OSError) as error:
            warn(path, f"invalid JSON: {error}")
            continue
        if not isinstance(document, dict):
            warn(path, "not a JSON object")
            continue
        declared = None
        pipfile = posixpath.join(posixpath.dirname(path), "Pipfile")
        if os.path.isfile(os.path.join(repo, pipfile)) and not os.path.islink(os.path.join(repo, pipfile)):
            pipfile_document = read_toml(repo, pipfile)
            if pipfile_document is not None:
                declared = {name for name, _ in pipfile_declarations(pipfile_document)}
        emitted = set()
        for category, entries in document.items():
            if category == "_meta" or not isinstance(entries, dict):
                continue
            for key, entry in entries.items():
                if not isinstance(entry, dict) or any(local in entry for local in LOCAL_PIPFILE_LOCK_ENTRY):
                    continue
                version = entry.get("version")
                if not isinstance(version, str):
                    continue
                if version.startswith("==="):
                    version = version[3:]
                elif version.startswith("=="):
                    version = version[2:]
                else:
                    continue
                name = canonicalize_name(key)
                if version == "" or (name, version) in emitted:
                    continue
                emitted.add((name, version))
                direct = "" if declared is None else ("true" if name in declared else "false")
                package(name, version, direct, path)


def main():
    mode, repo, paths = sys.argv[1], sys.argv[2], sys.argv[3:]
    if mode == "python":
        python_mode(repo, paths)
    elif mode == "pipenv":
        pipenv_mode(repo, paths)
    else:
        sys.exit(f"unknown mode {mode}")
    sys.stdout.write("".join(record + "\n" for record in records))


if __name__ == "__main__":
    main()
