"""Python requirements oracle for the Kasper hook e2e test.

    python requirements-oracle.py <repo dir> <requirements file path>...

Parses each file with pip-requirements-parser (pip's own requirements-file
parser, vendored: line continuations, comments, options such as -r, -c and
--hash, environment markers, extras) without following -r/-c includes, which
the hook does not follow either, and prints what the hook is expected to
report, as tab-separated records:

    node  package  PyPI  <PEP 503 name>  <version>  <direct>  <manifest>
    edge  PyPI  <name>@<version>  <name>@<version>  <manifest>

A requirement is pinned when its whole specifier is exactly one `==` clause
without a wildcard or one `===` clause (an exact pin). Any other requirement
(a range, a wildcard, several clauses or no specifier at all) is reported
direct and without a version, unless it names a local project of the same
file. Markers are ignored: the hook reports a requirement whatever the marker
says. Editable and URL requirements are not reported. Lines the parser
rejects are listed on stderr.

pip-compile and uv annotate each pin with `# via` comments (on the pin's
line, on the next comment line, or as a `# via` line followed by `#   item`
lines). A pin without such an annotation is direct. An annotated pin is
direct when an item names a requirements file (`-r file`) or a project
(`name (pyproject.toml)`), or names a local project of the same file
(`-e ...#egg=name` or `name @ file:...`); otherwise it is transitive, with an
edge from every item pinned in the same file. Other option items such as
`-c file` are ignored. The annotation belongs to the pin directly above it;
a blank line, an option line or an unpinned requirement in between ends it.
Unpinned requirements take no annotation and get no edges.
"""

import os
import re
import sys

from packaging.utils import canonicalize_name
from pip_requirements_parser import RequirementsFile


def exact_pin(requirement):
    if requirement.is_editable or requirement.link is not None or not requirement.specifier:
        return None
    clauses = list(requirement.specifier)
    if len(clauses) != 1:
        return None
    operator, version = clauses[0].operator, clauses[0].version
    if operator == "===" or (operator == "==" and not version.endswith(".*")):
        return version
    return None


NAME = re.compile(r"^[A-Za-z0-9][A-Za-z0-9._-]*")
EGG = re.compile(r"#egg=([A-Za-z0-9][A-Za-z0-9._-]*)")


class Pin:
    def __init__(self, name, version):
        self.name, self.version = name, version
        self.annotated = False
        self.via_project = False
        self.parents = []


def read_via_items(pin, text):
    for item in (item.strip() for item in text.split(",")):
        if item == "":
            continue
        pin.annotated = True
        if re.match(r"^(-r|--requirement)([ \t=]|$)", item) or (" (" in item and item.endswith(")")):
            pin.via_project = True
        elif item.startswith("-"):
            continue
        elif NAME.match(item):
            pin.parents.append(canonicalize_name(NAME.match(item).group(0)))


def logical_line(lines, number):
    text = ""
    while number <= len(lines):
        line = lines[number - 1].rstrip("\r")
        if not line.endswith("\\"):
            return text + line
        text += line[:-1] + " "
        number += 1
    return text


def inline_comment(line):
    position = line.find("#")
    if position == 0 or (position > 0 and line[position - 1] in " \t"):
        return line[position + 1:]
    return ""


def annotated_pins(path, parsed):
    with open(path, encoding="utf-8", errors="replace") as requirements_file:
        lines = requirements_file.read().split("\n")
    events = {}
    blank = set()
    continued = False
    for number, line in enumerate(lines, 1):
        if line.strip() == "" and not continued:
            blank.add(number)
        continued = line.rstrip("\r").endswith("\\")
    local_projects = set()
    unpinned = []
    for requirement in parsed.requirements:
        if requirement.is_editable:
            match = EGG.search(requirement.line)
            if match:
                local_projects.add(canonicalize_name(match.group(1)))
            events[requirement.line_number] = ("other", None)
        elif requirement.link is not None:
            if requirement.link.url.startswith("file:"):
                local_projects.add(canonicalize_name(requirement.name))
            events[requirement.line_number] = ("other", None)
        else:
            version = exact_pin(requirement)
            if version is None:
                unpinned.append(canonicalize_name(requirement.name))
                events[requirement.line_number] = ("other", None)
            else:
                events[requirement.line_number] = ("pin", Pin(canonicalize_name(requirement.name), version))
    for comment in parsed.comments:
        events.setdefault(comment.line_number, ("comment", comment.line))
    for option in parsed.options:
        events.setdefault(option.line_number, ("other", None))
    for invalid in parsed.invalid_lines:
        events.setdefault(invalid.line_number, ("other", None))
    for number in blank:
        events.setdefault(number, ("other", None))
    pins = []
    current = None
    block_open = False
    for number in sorted(events):
        kind, value = events[number]
        if kind == "comment":
            text = value.strip()[1:]
            if re.match(r"^[ \t]*via([ \t]|$)", text):
                rest = re.sub(r"^[ \t]*via", "", text, count=1)
                block_open = rest.strip() == ""
                if current is not None:
                    read_via_items(current, rest)
            elif block_open and re.match(r"^[ \t][ \t]+[^ \t]", text):
                if current is not None:
                    read_via_items(current, text)
            else:
                block_open = False
            continue
        block_open = False
        current = None
        if kind == "pin":
            current = value
            pins.append(value)
            comment = inline_comment(logical_line(lines, number)).strip()
            if re.match(r"^via[ \t]", comment):
                read_via_items(value, comment[3:])
    return pins, unpinned, local_projects


def main():
    repo, manifests = sys.argv[1], sys.argv[2:]
    for manifest in manifests:
        path = os.path.join(repo, manifest)
        parsed = RequirementsFile.from_file(path, include_nested=False)
        for invalid in parsed.invalid_lines:
            print(f"requirements oracle: {manifest}:{invalid.line_number}: unparseable: {invalid.line!r}", file=sys.stderr)
        pins, unpinned, local_projects = annotated_pins(path, parsed)
        pinned = {pin.name: pin.version for pin in pins}
        for pin in pins:
            direct = not pin.annotated or pin.via_project or any(parent in local_projects for parent in pin.parents)
            print(f"node\tpackage\tPyPI\t{pin.name}\t{pin.version}\t{'true' if direct else 'false'}\t{manifest}")
            for parent in pin.parents:
                if parent in pinned:
                    print(f"edge\tPyPI\t{parent}@{pinned[parent]}\t{pin.name}@{pin.version}\t{manifest}")
        for name in unpinned:
            if name not in local_projects:
                print(f"node\tpackage\tPyPI\t{name}\t\ttrue\t{manifest}")


if __name__ == "__main__":
    main()
