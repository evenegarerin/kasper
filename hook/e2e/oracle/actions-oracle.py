import os
import re
import sys

import yaml

WORKFLOW_PATH = re.compile(r"\.github/workflows/[^/]+\.ya?ml")
FULL_VERSION = re.compile(r"[vV]?[0-9]+\.[0-9]+\.[0-9]+(\.[0-9]+)*(-[0-9A-Za-z.-]+)?(\+[0-9A-Za-z.-]+)?")
COMMIT_SHA = re.compile(r"[0-9A-Fa-f]{40}")
OWNER = re.compile(r"[A-Za-z0-9][A-Za-z0-9_.-]*")
REPOSITORY = re.compile(r"[A-Za-z0-9_.-]+")
IMAGE_NAME = re.compile(r"[a-z0-9]+([._-]+[a-z0-9]+)*(:[0-9]+)?(/[a-z0-9]+([._-]+[a-z0-9]+)*)*")
IMAGE_TAG = re.compile(r"[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}")
IMAGE_DIGEST = re.compile(r"[a-z0-9]+([+._-][a-z0-9]+)*:[A-Za-z0-9=_-]+")
NULL_TAG = "tag:yaml.org,2002:null"

records = []


def without_v(version):
    return version[1:] if version[:1] in ("v", "V") else version


def comment_after(lines, node):
    mark = node.end_mark
    if mark.line >= len(lines):
        return None
    found = re.search(r"(^|[ \t])#(.*)$", lines[mark.line][mark.column:])
    return found.group(2) if found else None


def version_in_comment(comment):
    if comment is None:
        return ""
    words = comment.split()
    if not words:
        return ""
    word = words[0]
    if word.startswith("tag="):
        word = word[len("tag="):]
    elif word.startswith("ratchet:"):
        word = word[len("ratchet:"):]
    word = word.rpartition("@")[2]
    return without_v(word) if FULL_VERSION.fullmatch(word) else ""


def ref_version(ref, comment):
    if FULL_VERSION.fullmatch(ref):
        return without_v(ref)
    if COMMIT_SHA.fullmatch(ref):
        return version_in_comment(comment)
    return ""


def image_record(reference, source):
    name, _, digest = reference.partition("@")
    has_digest = "@" in reference
    slash = name.rfind("/")
    colon = name.find(":", slash + 1)
    tag = None
    if colon >= 0:
        name, tag = name[:colon], name[colon + 1:]
        if tag == "":
            return
    name = name.lower()
    if not IMAGE_NAME.fullmatch(name):
        return
    if has_digest and not IMAGE_DIGEST.fullmatch(digest):
        return
    if tag is not None:
        if not IMAGE_TAG.fullmatch(tag):
            return
        version = tag
    else:
        version = "" if has_digest else "latest"
    for registry in ("docker.io/", "index.docker.io/", "registry-1.docker.io/"):
        if name.startswith(registry):
            name = name[len(registry):]
            break
    if re.fullmatch(r"library/[^/]+", name):
        name = name[len("library/"):]
    if name == "scratch":
        return
    records.append(f"node\tcontainer-image\tdocker\t{name}\t{version}\ttrue\t{source}")


def uses_record(node, lines, source):
    if not isinstance(node, yaml.ScalarNode) or node.tag == NULL_TAG:
        return
    value = node.value.strip()
    if value == "" or "${{" in value:
        return
    if value.startswith("docker://"):
        image_record(value[len("docker://"):], source)
        return
    if value.startswith("./"):
        return
    parts = value.split("@")
    if len(parts) != 2 or parts[1] == "":
        return
    segments = parts[0].split("/")
    if len(segments) < 2 or not OWNER.fullmatch(segments[0]) or not REPOSITORY.fullmatch(segments[1]):
        return
    name = f"{segments[0]}/{segments[1]}".lower()
    version = ref_version(parts[1], comment_after(lines, node))
    records.append(f"node\tpackage\tGitHub Actions\t{name}\t{version}\ttrue\t{source}")


def mapping_items(node):
    if not isinstance(node, yaml.MappingNode):
        return []
    return [(key.value, value) for key, value in node.value if isinstance(key, yaml.ScalarNode)]


def mapping_value(node, wanted):
    for key, value in mapping_items(node):
        if key == wanted:
            return value
    return None


def steps_records(steps, lines, source):
    if not isinstance(steps, yaml.SequenceNode):
        return
    for step in steps.value:
        uses = mapping_value(step, "uses")
        if uses is not None:
            uses_record(uses, lines, source)


def workflow_records(root, lines, source):
    for _, job in mapping_items(mapping_value(root, "jobs")):
        uses = mapping_value(job, "uses")
        if uses is not None:
            uses_record(uses, lines, source)
        steps_records(mapping_value(job, "steps"), lines, source)


def action_records(root, lines, source):
    runs = mapping_value(root, "runs")
    steps_records(mapping_value(runs, "steps"), lines, source)
    using = mapping_value(runs, "using")
    image = mapping_value(runs, "image")
    if isinstance(using, yaml.ScalarNode) and using.value.lower() == "docker" and isinstance(image, yaml.ScalarNode) and image.value.startswith("docker://"):
        image_record(image.value[len("docker://"):], source)


def main():
    repo = sys.argv[1]
    for path in sys.argv[2:]:
        with open(os.path.join(repo, path), encoding="utf-8", errors="replace") as file:
            text = file.read()
        try:
            root = yaml.compose(text, Loader=yaml.SafeLoader)
        except yaml.YAMLError as error:
            print(f"{path}: not valid YAML: {error}", file=sys.stderr)
            continue
        lines = re.split("\r\n|[\n\r\x85\u2028\u2029]", text)
        if WORKFLOW_PATH.fullmatch(path):
            workflow_records(root, lines, path)
        else:
            action_records(root, lines, path)
    sys.stdout.write("".join(record + "\n" for record in records))


if __name__ == "__main__":
    main()
