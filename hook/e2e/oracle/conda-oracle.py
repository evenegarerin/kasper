import os
import re
import sys

from conda.env.env import from_file
from conda.models.match_spec import MatchSpec
from packaging.requirements import InvalidRequirement, Requirement
from packaging.specifiers import SpecifierSet
from packaging.utils import canonicalize_name

RUNTIME_VERSION = re.compile(r"^[0-9]+(\.[0-9]+)*$")

records = []


def warn(path, message):
    print(f"conda oracle: {path}: {message}", file=sys.stderr)


def exact_version_of(specifier):
    specifiers = list(SpecifierSet(str(specifier)))
    if len(specifiers) != 1:
        return ""
    operator, version = specifiers[0].operator, specifiers[0].version
    if operator == "===" or (operator == "==" and not version.endswith(".*")):
        return version
    return ""


def read_pip_requirement(text, path):
    text = text.strip()
    if text.startswith("-"):
        return
    try:
        requirement = Requirement(text)
    except InvalidRequirement:
        return
    if requirement.url:
        return
    records.append(f"node\tpackage\tPyPI\t{canonicalize_name(requirement.name)}\t{exact_version_of(requirement.specifier)}\ttrue\t{path}")


def read_conda_specification(text, path):
    try:
        specification = MatchSpec(text)
    except Exception:
        return
    if specification.name != "python" or specification.version is None:
        return
    version = str(specification.version)
    if version.endswith(".*"):
        version = version[:-2]
    if RUNTIME_VERSION.match(version):
        records.append(f"node\truntime\truntime\tpython\t{version}\t\t{path}")


def scan(repo, path):
    try:
        environment = from_file(os.path.join(repo, path))
    except Exception as error:
        warn(path, f"{type(error).__name__}: {error}")
        return
    for text in environment.dependencies.get("conda", []):
        read_conda_specification(str(text), path)
    for text in environment.dependencies.get("pip", []):
        read_pip_requirement(str(text), path)


def main():
    repo, paths = sys.argv[1], sys.argv[2:]
    for path in paths:
        scan(repo, path)
    sys.stdout.write("".join(record + "\n" for record in records))


if __name__ == "__main__":
    main()
