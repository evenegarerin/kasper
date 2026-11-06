"""Python requirements oracle for the Kasper hook e2e test.

    python requirements-oracle.py <repo dir> <requirements*.txt path>...

Parses each file with pip-requirements-parser (pip's own requirements-file
parser, vendored: line continuations, comments, options such as -r, -c and
--hash, environment markers, extras) without following -r/-c includes, which
the hook does not follow either, and prints what the hook is expected to
report, as tab-separated records:

    node  package  PyPI  <PEP 503 name>  <version>  true  <manifest>

A requirement counts when its whole specifier is exactly one `==` clause
without a wildcard (an exact pin). Markers are ignored: the hook reports a
pin whatever the marker says. Editable, URL and unpinned requirements are not
reported. Lines the parser rejects are listed on stderr.
"""

import os
import sys

from packaging.utils import canonicalize_name
from pip_requirements_parser import RequirementsFile


def exact_pin(requirement):
    if requirement.is_editable or requirement.link is not None or not requirement.specifier:
        return None
    clauses = list(requirement.specifier)
    if len(clauses) != 1 or clauses[0].operator != "==" or clauses[0].version.endswith(".*"):
        return None
    return clauses[0].version


def main():
    repo, manifests = sys.argv[1], sys.argv[2:]
    for manifest in manifests:
        parsed = RequirementsFile.from_file(os.path.join(repo, manifest), include_nested=False)
        for invalid in parsed.invalid_lines:
            print(f"requirements oracle: {manifest}:{invalid.line_number}: unparseable: {invalid.line!r}", file=sys.stderr)
        for requirement in parsed.requirements:
            version = exact_pin(requirement)
            if version is None:
                continue
            name = canonicalize_name(requirement.name)
            print(f"node\tpackage\tPyPI\t{name}\t{version}\ttrue\t{manifest}")


if __name__ == "__main__":
    main()
