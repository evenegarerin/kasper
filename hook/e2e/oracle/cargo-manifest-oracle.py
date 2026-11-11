import os
import posixpath
import re
import sys
import tomllib

DEPENDENCY_TABLES = ("dependencies", "dev-dependencies", "build-dependencies", "dev_dependencies", "build_dependencies")
EXACT_REQUIREMENT = re.compile(r"^=\s*([0-9]+\.[0-9]+\.[0-9]+(-[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?(\+[0-9A-Za-z-]+(\.[0-9A-Za-z-]+)*)?)$")

records = []


def warn(path, message):
    print(f"cargo manifest oracle: {path}: {message}", file=sys.stderr)


def exact_version(requirement):
    if not isinstance(requirement, str):
        return ""
    match = EXACT_REQUIREMENT.match(requirement.strip())
    return match.group(1) if match else ""


def declaration(key, value):
    if isinstance(value, str):
        return key, exact_version(value)
    if not isinstance(value, dict):
        return None
    if "path" in value or "git" in value or "registry-index" in value:
        return None
    if "registry" in value and value["registry"] != "crates-io":
        return None
    name = value["package"] if isinstance(value.get("package"), str) else key
    return name, exact_version(value.get("version"))


def workspace_root_of(directory, roots):
    while True:
        if directory in roots:
            return roots[directory]
        if directory == "":
            return None
        directory = posixpath.dirname(directory.rstrip("/"))
        directory = directory + "/" if directory else ""


def dependency_tables(document):
    for key in DEPENDENCY_TABLES:
        yield document.get(key)
    targets = document.get("target")
    if isinstance(targets, dict):
        for target in targets.values():
            if isinstance(target, dict):
                for key in DEPENDENCY_TABLES:
                    yield target.get(key)


def main():
    repo, paths = sys.argv[1], sys.argv[2:]
    documents = {}
    roots = {}
    for path in paths:
        try:
            with open(os.path.join(repo, path), "rb") as manifest:
                documents[path] = tomllib.load(manifest)
        except (tomllib.TOMLDecodeError, UnicodeDecodeError, OSError) as error:
            warn(path, str(error))
            continue
        directory = path[: -len("Cargo.toml")]
        if isinstance(documents[path].get("workspace"), dict):
            roots[directory] = documents[path]
    for path, document in documents.items():
        root = workspace_root_of(path[: -len("Cargo.toml")], roots)
        inherited = root.get("workspace", {}).get("dependencies", {}) if root else {}
        if not isinstance(inherited, dict):
            inherited = {}
        for table in dependency_tables(document):
            if not isinstance(table, dict):
                continue
            for key, value in table.items():
                if isinstance(value, dict) and value.get("workspace") is True:
                    if key not in inherited:
                        continue
                    value = inherited[key]
                found = declaration(key, value)
                if found:
                    records.append(f"node\tpackage\tcrates.io\t{found[0]}\t{found[1]}\ttrue\t{path}")
    sys.stdout.write("".join(record + "\n" for record in records))


if __name__ == "__main__":
    main()
