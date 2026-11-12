import json
import sys

from packageurl import PackageURL

PURL_TYPES = {"npm": "npm", "Go": "golang", "PyPI": "pypi", "Maven": "maven", "crates.io": "cargo", "Packagist": "composer", "RubyGems": "gem", "NuGet": "nuget", "SwiftURL": "swift", "Pub": "pub", "GitHub Actions": "githubactions"}
ECOSYSTEMS_BY_PURL_TYPE = {purl_type: ecosystem for ecosystem, purl_type in PURL_TYPES.items()}
SLASH_GROUP_ECOSYSTEMS = ("npm", "Go", "Packagist", "SwiftURL", "GitHub Actions")
KINDS = {"library": "package", "container": "container-image", "platform": "runtime"}
ROOT_REF = "kasper:repository"
problems = []


def problem(kind, ecosystem, subject, detail="-", info=""):
    problems.append("\t".join([kind, ecosystem, subject, detail, info]))


def no_duplicate_keys(pairs):
    keys = [key for key, _ in pairs]
    for key in sorted({key for key in keys if keys.count(key) > 1}):
        problem("payload", "-", f"duplicate object key {key}")
    return dict(pairs)


def ecosystem_of(component, kind):
    if kind == "container-image":
        return "docker"
    if kind == "runtime":
        return "runtime"
    purl = component.get("purl")
    if purl is None:
        problem("purl", "-", component.get("name", ""), "missing")
        return "-"
    try:
        purl_type = PackageURL.from_string(purl).type
    except ValueError as error:
        problem("purl", "-", purl, "invalid", str(error))
        return "-"
    if purl_type not in ECOSYSTEMS_BY_PURL_TYPE:
        problem("purl", "-", purl, "unknown purl type")
        return "-"
    return ECOSYSTEMS_BY_PURL_TYPE[purl_type]


def full_name(component, ecosystem):
    name, group = component.get("name", ""), component.get("group")
    if group is None:
        return name
    if group == "" or name == "":
        problem("payload", ecosystem, f"{component.get('bom-ref')} has an empty group or name part")
    if ecosystem == "Maven":
        if ":" in group:
            problem("payload", ecosystem, f"{component.get('bom-ref')} Maven group contains a colon")
        return f"{group}:{name}"
    if ecosystem in SLASH_GROUP_ECOSYSTEMS:
        if "/" in name:
            problem("payload", ecosystem, f"{component.get('bom-ref')} is not split at the last slash")
        return f"{group}/{name}"
    problem("payload", ecosystem, f"{component.get('bom-ref')} has a group, but {ecosystem} names are never split")
    return f"{group}/{name}"


def canonical_purl(ecosystem, name, version):
    namespace = None
    if ecosystem == "Maven":
        namespace, _, name = name.partition(":")
    elif "/" in name and ecosystem in SLASH_GROUP_ECOSYSTEMS:
        namespace, _, name = name.rpartition("/")
    return PackageURL(PURL_TYPES[ecosystem], namespace, name, version or None).to_string()


def check_purl(technology, purl):
    if technology["kind"] != "package" or technology["ecosystem"] not in PURL_TYPES:
        return
    try:
        expected = canonical_purl(technology["ecosystem"], technology["name"], technology["version"])
    except (ValueError, KeyError) as error:
        problem("purl", technology["ecosystem"], purl, "invalid", str(error))
        return
    if purl != expected:
        problem("purl", technology["ecosystem"], purl, f"expected={expected}")


def check_header(document):
    metadata = document.get("metadata")
    if document.get("bomFormat") != "CycloneDX" or document.get("specVersion") != "1.6" or not isinstance(metadata, dict):
        problem("payload", "-", "no CycloneDX 1.6 document")
        return
    root = metadata.get("component") or {}
    if root.get("bom-ref") != ROOT_REF:
        problem("payload", "-", f"metadata.component bom-ref is not {ROOT_REF}")
    names = [prop.get("name") for prop in metadata.get("properties", [])]
    for required in ("kasper:git:branch", "kasper:git:commit"):
        if required not in names:
            problem("payload", "-", f"property {required} missing")


def technologies_of(components):
    technologies = []
    for component in components:
        kind = KINDS.get(component.get("type"))
        if kind is None:
            problem("payload", "-", f"{component.get('bom-ref')} has unknown type {component.get('type')}")
            continue
        ecosystem = ecosystem_of(component, kind)
        if kind != "package" and "purl" in component:
            problem("payload", ecosystem, f"{component.get('bom-ref')} is not a package but has a purl")
        occurrences = component.get("evidence", {}).get("occurrences", [])
        technology = {
            "id": component.get("bom-ref"),
            "kind": kind,
            "ecosystem": ecosystem,
            "name": full_name(component, ecosystem),
            "version": component.get("version", ""),
            "source": occurrences[0].get("location", "") if occurrences else "",
        }
        if "purl" in component:
            check_purl(technology, component["purl"])
        technologies.append(technology)
    return technologies


def dependency_map(dependencies, by_id):
    depends_on = {}
    for position, entry in enumerate(dependencies):
        ref, children = entry.get("ref"), entry.get("dependsOn", [])
        if position == 0 and ref != ROOT_REF:
            problem("payload", "-", f"first dependency entry is not {ROOT_REF}")
        if ref in depends_on:
            problem("payload", "-", f"dependency entry for {ref} listed twice")
        if ref != ROOT_REF and ref not in by_id:
            problem("payload", "-", f"dependency entry {ref} does not name a component")
        if ref != ROOT_REF and not children:
            problem("payload", "-", f"dependency entry {ref} has no children")
        if len(set(children)) != len(children):
            problem("payload", "-", f"{ref} lists a dependsOn ref twice")
        if children != sorted(children, key=lambda child: child.encode("utf-8")):
            problem("payload", "-", f"{ref} dependsOn is not sorted")
        depends_on[ref] = children
    if ROOT_REF not in depends_on:
        problem("payload", "-", f"no dependency entry for {ROOT_REF}")
    return depends_on


def main():
    with open(sys.argv[1], "rb") as payload_file:
        raw = payload_file.read()
    try:
        document = json.loads(raw.decode("utf-8"), object_pairs_hook=no_duplicate_keys)
    except (UnicodeDecodeError, json.JSONDecodeError) as error:
        problem("payload", "-", "not valid UTF-8 JSON", "-", str(error))
        document = {}
    check_header(document)
    components = document.get("components")
    dependencies = document.get("dependencies")
    if not isinstance(components, list) or not isinstance(dependencies, list):
        problem("payload", "-", "no components / dependencies array")
        components, dependencies = [], []
    technologies = technologies_of(components)
    by_id = {}
    identities = set()
    for technology in technologies:
        identifier = technology["id"]
        if identifier in by_id or identifier == ROOT_REF:
            problem("payload", "-", f"duplicate id {identifier}")
        by_id[identifier] = technology
        identity = (technology["kind"], technology["ecosystem"], technology["name"], technology["version"])
        if identity in identities:
            problem("payload", technology["ecosystem"], f"technology listed twice: {identity[2]}@{identity[3]}")
        identities.add(identity)
    depends_on = dependency_map(dependencies, by_id)
    direct = set()
    for child_id in depends_on.get(ROOT_REF, []):
        if child_id not in by_id:
            problem("payload", "-", f"{ROOT_REF} dependsOn {child_id} does not name a component")
        direct.add(child_id)
    records = []
    for technology in technologies:
        direct_text = "true" if technology["id"] in direct else "false"
        records.append("\t".join(["node", technology["kind"], technology["ecosystem"], technology["name"], technology["version"], direct_text, technology["source"]]))
        for child_id in depends_on.get(technology["id"], []):
            child = by_id.get(child_id)
            if child is None or child_id == technology["id"]:
                problem("payload", technology["ecosystem"], f"{technology['id']} dependsOn {child_id} does not name another technology")
                continue
            parent_key = f"{technology['name']}@{technology['version']}"
            child_key = f"{child['name']}@{child['version']}"
            records.append("\t".join(["edge", technology["ecosystem"], parent_key, child_key, technology["source"]]))
    sys.stdout.write("".join(record + "\n" for record in records))
    sys.stderr.write("".join(line + "\n" for line in problems))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
