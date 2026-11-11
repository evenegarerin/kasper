"""Payload checker for the Kasper hook e2e test.

    python check-payload.py <payload.json>

Validates the scan-v1 document that `script.sh --user-mode` printed and turns
it into the same tab-separated records the oracles print (stdout):

    node  <kind>  <ecosystem>  <name>  <version>  <direct>  <source>
    edge  <ecosystem>  <name>@<version>  <name>@<version>  <source>

Problems go to stderr in the harness's difference format (type, ecosystem,
subject, detail, info) and make the exit status 1:
- payload: not strict UTF-8 JSON, duplicate object keys, no schemaVersion 1
  or technologies array, a duplicate id, a dependsOn entry that does not name
  another technology (or names it twice), two technologies with the same
  kind, ecosystem, name and version (the hook merges those);
- purl: a package purl that does not parse, or differs from the canonical
  purl packageurl-python builds from the technology's ecosystem, name and
  version (npm scope and Go path prefix as namespace, Maven groupId as
  namespace).
"""

import json
import sys

from packageurl import PackageURL

PURL_TYPES = {"npm": "npm", "Go": "golang", "PyPI": "pypi", "Maven": "maven", "crates.io": "cargo", "Packagist": "composer", "RubyGems": "gem", "NuGet": "nuget", "SwiftURL": "swift", "Pub": "pub", "GitHub Actions": "githubactions"}
problems = []


def problem(kind, ecosystem, subject, detail="-", info=""):
    problems.append("\t".join([kind, ecosystem, subject, detail, info]))


def no_duplicate_keys(pairs):
    keys = [key for key, _ in pairs]
    for key in sorted({key for key in keys if keys.count(key) > 1}):
        problem("payload", "-", f"duplicate object key {key}")
    return dict(pairs)


def canonical_purl(technology):
    ecosystem, name = technology["ecosystem"], technology["name"]
    namespace = None
    if ecosystem == "Maven":
        namespace, _, name = name.partition(":")
    elif "/" in name and ecosystem in ("npm", "Go", "Packagist", "SwiftURL", "GitHub Actions"):
        namespace, _, name = name.rpartition("/")
    return PackageURL(PURL_TYPES[ecosystem], namespace, name, technology.get("version") or None).to_string()


def check_purl(technology):
    if technology["kind"] != "package":
        return
    ecosystem, purl = technology["ecosystem"], technology.get("purl")
    if purl is None:
        problem("purl", ecosystem, technology["name"], "missing")
        return
    try:
        PackageURL.from_string(purl)
        expected = canonical_purl(technology)
    except (ValueError, KeyError) as error:
        problem("purl", ecosystem, purl, "invalid", str(error))
        return
    if purl != expected:
        problem("purl", ecosystem, purl, f"expected={expected}")


def main():
    with open(sys.argv[1], "rb") as payload_file:
        raw = payload_file.read()
    try:
        document = json.loads(raw.decode("utf-8"), object_pairs_hook=no_duplicate_keys)
    except (UnicodeDecodeError, json.JSONDecodeError) as error:
        problem("payload", "-", "not valid UTF-8 JSON", "-", str(error))
        document = {}
    technologies = document.get("technologies")
    if document.get("schemaVersion") != 1 or not isinstance(technologies, list):
        problem("payload", "-", "no schemaVersion 1 / technologies array")
        technologies = []
    by_id = {}
    identities = set()
    for technology in technologies:
        identifier = technology.get("id")
        if identifier in by_id:
            problem("payload", "-", f"duplicate id {identifier}")
        by_id[identifier] = technology
        identity = (technology["kind"], technology["ecosystem"], technology["name"], technology.get("version", ""))
        if identity in identities:
            problem("payload", technology["ecosystem"], f"technology listed twice: {identity[2]}@{identity[3]}")
        identities.add(identity)
        check_purl(technology)
    records = []
    for technology in technologies:
        direct = technology.get("direct")
        direct_text = "" if direct is None else ("true" if direct else "false")
        version = technology.get("version", "")
        source = technology.get("source", "")
        records.append("\t".join(["node", technology["kind"], technology["ecosystem"], technology["name"], version, direct_text, source]))
        depends_on = technology.get("dependsOn", [])
        if len(set(depends_on)) != len(depends_on):
            problem("payload", technology["ecosystem"], f"{technology['id']} lists a dependsOn id twice")
        for child_id in depends_on:
            child = by_id.get(child_id)
            if child is None or child_id == technology["id"]:
                problem("payload", technology["ecosystem"], f"{technology['id']} dependsOn {child_id} does not name another technology")
                continue
            parent_key = f"{technology['name']}@{version}"
            child_key = f"{child['name']}@{child.get('version', '')}"
            records.append("\t".join(["edge", technology["ecosystem"], parent_key, child_key, source]))
    sys.stdout.write("".join(record + "\n" for record in records))
    sys.stderr.write("".join(line + "\n" for line in problems))
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main())
