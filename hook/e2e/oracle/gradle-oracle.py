import os
import re
import sys
import tomllib

COORDINATE = re.compile(r"^[A-Za-z0-9_.-]+$")
LOCK_VERSION = re.compile(r"^[A-Za-z0-9_.+-]+$")
DISTRIBUTION = re.compile(r"^gradle-([0-9][0-9A-Za-z.+-]*)-(?:bin|all)\.zip$")


def exact(version):
    if not isinstance(version, str) or version == "":
        return False
    if re.search(r"[\[\](),+ \t$]", version):
        return False
    return not version.startswith("latest.")


def simple_version(version):
    if not isinstance(version, str):
        return ""
    if "!!" in version:
        strictly, preferred = version.split("!!", 1)
        if exact(preferred):
            return preferred
        version = strictly
    return version if exact(version) else ""


def rich_version(table):
    for key in ("strictly", "require", "prefer"):
        if exact(table.get(key)):
            return table[key]
    return ""


def named_version(versions, name):
    value = versions.get(name)
    if isinstance(value, dict):
        return rich_version(value)
    return simple_version(value)


def entry_version(entry, versions):
    version = entry.get("version")
    if isinstance(version, str):
        return simple_version(version)
    if isinstance(version, dict):
        if "ref" in version:
            return named_version(versions, version["ref"])
        return rich_version(version)
    return ""


class Records:
    def __init__(self):
        self.lines = []
        self.declared = set()

    def package(self, group, artifact, version, direct, source):
        self.lines.append(f"node\tpackage\tMaven\t{group}:{artifact}\t{version}\t{direct}\t{source}")

    def declare(self, group, artifact, version, source):
        self.declared.add(f"{group}:{artifact}")
        self.package(group, artifact, version, "true", source)
        if f"{group}:{artifact}" == "org.jetbrains.kotlin:kotlin-gradle-plugin" and version:
            self.runtime("kotlin", version, source)

    def runtime(self, name, version, source):
        self.lines.append(f"node\truntime\truntime\t{name}\t{version}\t\t{source}")

    def plugin(self, identifier, version, source):
        if not version:
            return
        if identifier == "org.springframework.boot":
            self.declare("org.springframework.boot", "spring-boot-gradle-plugin", version, source)
        elif identifier.startswith("org.jetbrains.kotlin."):
            self.runtime("kotlin", version, source)


def read_catalog(repo, path, records):
    with open(os.path.join(repo, path), "rb") as handle:
        catalog = tomllib.load(handle)
    versions = catalog.get("versions", {})
    for entry in catalog.get("libraries", {}).values():
        if isinstance(entry, str):
            parts = entry.split(":")
            if len(parts) not in (2, 3):
                continue
            group, artifact = parts[0], parts[1]
            version = simple_version(parts[2]) if len(parts) == 3 else ""
        else:
            if "module" in entry:
                parts = entry["module"].split(":")
                if len(parts) != 2:
                    continue
                group, artifact = parts
            else:
                group, artifact = entry.get("group", ""), entry.get("name", "")
            version = entry_version(entry, versions)
        if COORDINATE.match(group) and COORDINATE.match(artifact):
            records.declare(group, artifact, version, path)
    for entry in catalog.get("plugins", {}).values():
        if isinstance(entry, str):
            parts = entry.split(":")
            if len(parts) == 2:
                records.plugin(parts[0], simple_version(parts[1]), path)
        elif "id" in entry:
            records.plugin(entry["id"], entry_version(entry, versions), path)
    if "kotlin" in versions:
        version = named_version(versions, "kotlin")
        if version:
            records.runtime("kotlin", version, path)


def properties_value(raw):
    result = []
    characters = iter(raw)
    for character in characters:
        if character != "\\":
            result.append(character)
            continue
        escaped = next(characters, "")
        result.append({"t": "\t", "n": "\n", "r": "\r", "f": "\f"}.get(escaped, escaped))
    return "".join(result)


def read_wrapper(repo, path, records):
    with open(os.path.join(repo, path), encoding="latin-1") as handle:
        lines = handle.read().splitlines()
    url = ""
    for line in lines:
        match = re.match(r"^[ \t\f]*distributionUrl[ \t\f]*[=:][ \t\f]*(.*)$", line)
        if match:
            url = properties_value(match.group(1)).rstrip(" \t\f")
    if not url:
        return
    match = DISTRIBUTION.match(url.rsplit("/", 1)[-1])
    if match:
        records.runtime("gradle", match.group(1), path)
    else:
        print(f"gradle oracle: {path}: distributionUrl names no Gradle distribution: {url}", file=sys.stderr)


def read_lockfile(repo, path):
    legacy = re.search(r"(^|/)gradle/dependency-locks/[^/]*\.lockfile$", path) is not None
    entries = []
    with open(os.path.join(repo, path), encoding="utf-8") as handle:
        for number, line in enumerate(handle.read().splitlines(), 1):
            if re.match(r"^[ \t]*(#.*)?$", line):
                continue
            entry = line
            if not legacy:
                if "=" not in entry:
                    print(f"gradle oracle: {path}:{number}: not a lockfile entry", file=sys.stderr)
                    return []
                entry = entry.split("=", 1)[0]
                if entry == "empty":
                    continue
            parts = entry.split(":")
            if len(parts) != 3 or not COORDINATE.match(parts[0]) or not COORDINATE.match(parts[1]) or not LOCK_VERSION.match(parts[2]):
                print(f"gradle oracle: {path}:{number}: not a lockfile entry", file=sys.stderr)
                return []
            entries.append(parts)
    return entries


def read_reviewed(reviewed, paths, records):
    with open(reviewed, encoding="utf-8") as handle:
        for number, line in enumerate(handle.read().splitlines(), 1):
            if line == "" or line.startswith("#") or line.startswith("unreviewed\t"):
                continue
            fields = line.split("\t")
            if len(fields) != 7 or fields[0] != "node":
                raise SystemExit(f"gradle oracle: {reviewed}:{number}: not a node record")
            if fields[6] not in paths:
                raise SystemExit(f"gradle oracle: {reviewed}:{number}: {fields[6]} is not a listed manifest")
            if fields[1] == "package" and fields[5] == "true":
                records.declared.add(fields[3])
            records.lines.append(line)


def kind_of(path):
    name = path.rsplit("/", 1)[-1]
    if name.endswith(".versions.toml"):
        return "catalog"
    if name.endswith(".lockfile"):
        return "lockfile"
    if name == "gradle-wrapper.properties":
        return "wrapper"
    return "other"


def main():
    repo, reviewed, paths = sys.argv[1], sys.argv[2], sys.argv[3:]
    records = Records()
    read_reviewed(reviewed, set(paths), records)
    lockfiles = []
    for path in paths:
        kind = kind_of(path)
        if kind == "catalog":
            try:
                read_catalog(repo, path, records)
            except tomllib.TOMLDecodeError as error:
                print(f"gradle oracle: {path}: invalid TOML: {error}", file=sys.stderr)
        elif kind == "wrapper":
            read_wrapper(repo, path, records)
        elif kind == "lockfile":
            lockfiles.append(path)
    for path in lockfiles:
        for group, artifact, version in read_lockfile(repo, path):
            direct = "true" if f"{group}:{artifact}" in records.declared else "false"
            records.package(group, artifact, version, direct, path)
    for line in records.lines:
        print(line)


if __name__ == "__main__":
    main()
