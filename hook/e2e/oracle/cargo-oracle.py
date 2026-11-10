import os
import sys
import tomllib

REGISTRY_SOURCE_PREFIXES = ("registry+", "sparse+")
SUPPORTED_LOCK_VERSIONS = (1, 2, 3, 4)

records = []


def warn(path, message):
    print(f"cargo oracle: {path}: {message}", file=sys.stderr)


def parse_package_id(text):
    parts = text.split(" ")
    if not 1 <= len(parts) <= 3:
        raise ValueError(f"invalid package id {text!r}")
    name = parts[0]
    version = parts[1] if len(parts) > 1 else None
    source = None
    if len(parts) == 3:
        source = parts[2]
        if not (source.startswith("(") and source.endswith(")")):
            raise ValueError(f"invalid source in package id {text!r}")
        source = source[1:-1]
    return name, version, source


class Lock:
    def __init__(self, document):
        version = document.get("version")
        if version is not None and version not in SUPPORTED_LOCK_VERSIONS:
            raise ValueError(f"unsupported Cargo.lock version {version}")
        packages = document.get("package")
        if not isinstance(packages, list):
            raise ValueError("no [[package]] entries")
        self.packages = [self.entry(package) for package in packages]
        root = document.get("root")
        if isinstance(root, dict):
            self.packages.append(self.entry(root, local=True))
        self.by_name = {}
        for package in self.packages:
            self.by_name.setdefault(package["name"], {}).setdefault(package["version"], []).append(package)

    @staticmethod
    def entry(table, local=False):
        source = None if local else table.get("source")
        if source is None:
            role = "project"
        elif source.startswith(REGISTRY_SOURCE_PREFIXES):
            role = "package"
        else:
            role = "other"
        return {
            "name": table.get("name"),
            "version": table.get("version"),
            "source": source,
            "role": role,
            "dependencies": [dependency for dependency in table.get("dependencies", []) if isinstance(dependency, str)],
        }

    def lookup(self, text):
        name, version, source = parse_package_id(text)
        by_version = self.by_name.get(name)
        if not by_version:
            return None
        if version is None:
            if len(by_version) != 1:
                return None
            candidates = next(iter(by_version.values()))
        else:
            candidates = by_version.get(version, [])
        if source is not None:
            candidates = [candidate for candidate in candidates if candidate["source"] == source]
        elif len(candidates) > 1:
            candidates = [candidate for candidate in candidates if candidate["source"] is None] or candidates[:1]
        return candidates[0] if candidates else None


def scan(repo, path):
    with open(os.path.join(repo, path), "rb") as file:
        lock = Lock(tomllib.load(file))
    projects = [package for package in lock.packages if package["role"] == "project"]
    direct = set()
    for project in projects:
        for dependency in project["dependencies"]:
            target = lock.lookup(dependency)
            if target is not None and target["role"] == "package":
                direct.add((target["name"], target["version"]))
    seen = set()
    for package in lock.packages:
        if package["role"] != "package" or not package["name"] or not package["version"]:
            continue
        identity = (package["name"], package["version"])
        if identity not in seen:
            seen.add(identity)
            direct_text = ("true" if identity in direct else "false") if projects else ""
            records.append(f"node\tpackage\tcrates.io\t{identity[0]}\t{identity[1]}\t{direct_text}\t{path}")
        for dependency in package["dependencies"]:
            target = lock.lookup(dependency)
            if target is None or target["role"] != "package":
                continue
            records.append(f"edge\tcrates.io\t{identity[0]}@{identity[1]}\t{target['name']}@{target['version']}\t{path}")


def main():
    if len(sys.argv) < 2:
        print("usage: cargo-oracle.py <repo dir> <Cargo.lock path>...", file=sys.stderr)
        sys.exit(2)
    repo = sys.argv[1]
    for path in sys.argv[2:]:
        try:
            scan(repo, path)
        except (ValueError, UnicodeDecodeError, tomllib.TOMLDecodeError) as error:
            warn(path, error)
    for record in records:
        print(record)


main()
