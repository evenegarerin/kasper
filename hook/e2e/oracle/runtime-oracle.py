import json
import os
import posixpath
import re
import sys
import tomllib

TOOL_PRODUCTS = {
    "nodejs": "nodejs",
    "node": "nodejs",
    "golang": "go",
    "go": "go",
    "dotnet": "dotnet",
    "dotnet-core": "dotnet",
    "maven": "apache-maven",
    **{name: name for name in ("python", "ruby", "java", "terraform", "deno", "bun", "elixir", "erlang", "php", "rust", "kotlin", "gradle")},
}
SDKMAN_PRODUCTS = {"java": "java", "gradle": "gradle", "maven": "apache-maven", "kotlin": "kotlin"}
VERSION_FILE_PRODUCTS = {
    ".nvmrc": "nodejs",
    ".node-version": "nodejs",
    ".ruby-version": "ruby",
    ".java-version": "java",
    ".go-version": "go",
    ".terraform-version": "terraform",
}
EXACT_VERSION = re.compile(r"[0-9]+(\.[0-9]+)*")

records = []


def runtime(product, version, source):
    if product is None or not isinstance(version, str):
        return
    version = version.strip()
    if product == "java":
        version = re.sub(r"^([A-Za-z][A-Za-z0-9]*-)+", "", version)
        version = version.split("+", 1)[0]
        if re.match(r"1\.[0-9]", version):
            version = version[2:]
    elif product == "ruby":
        version = version.removeprefix("ruby-")
    elif product == "elixir":
        version = re.sub(r"-otp-[0-9]+$", "", version)
    if re.match(r"v[0-9]", version):
        version = version[1:]
    if EXACT_VERSION.fullmatch(version):
        records.append(f"node\truntime\truntime\t{product}\t{version}\t\t{source}")


def text_lines(repo, path):
    with open(os.path.join(repo, path), encoding="utf-8", errors="surrogateescape") as file:
        return file.read().splitlines()


def first_version_line(lines):
    for line in lines:
        line = re.sub(r"[ \t]+#.*$", "", line).strip()
        if line and not line.startswith("#"):
            return line
    return ""


def read_tool_versions(lines, path):
    seen = set()
    for line in lines:
        fields = line.split("#", 1)[0].split()
        if len(fields) < 2:
            continue
        product = TOOL_PRODUCTS.get(fields[0])
        if product is None or product in seen:
            continue
        seen.add(product)
        runtime(product, fields[1], path)


def read_sdkmanrc(lines, path):
    for line in lines:
        line = line.strip()
        if line.startswith("#") or "=" not in line:
            continue
        candidate, version = (part.strip() for part in line.split("=", 1))
        if candidate == "java":
            version = version.split("-", 1)[0]
        runtime(SDKMAN_PRODUCTS.get(candidate), version, path)


def read_mise(document, path):
    tools = document.get("tools")
    if not isinstance(tools, dict):
        return
    for tool, value in tools.items():
        product = TOOL_PRODUCTS.get(tool)
        if isinstance(value, list):
            value = value[0] if value else None
        if isinstance(value, dict):
            value = value.get("version")
        runtime(product, value, path)


def read_rust_toolchain_document(document, path):
    toolchain = document.get("toolchain")
    if isinstance(toolchain, dict):
        runtime("rust", toolchain.get("channel"), path)


def read_package_json(document, path):
    if not isinstance(document, dict):
        return
    for field in ("engines", "volta"):
        table = document.get(field)
        if isinstance(table, dict):
            runtime("nodejs", table.get("node"), path)


def scan(repo, path):
    name = posixpath.basename(path)
    if name == "package.json":
        with open(os.path.join(repo, path), "rb") as file:
            read_package_json(json.loads(file.read()), path)
        return
    lines = text_lines(repo, path)
    if name in VERSION_FILE_PRODUCTS:
        runtime(VERSION_FILE_PRODUCTS[name], first_version_line(lines), path)
    elif name == ".tool-versions":
        read_tool_versions(lines, path)
    elif name == ".sdkmanrc":
        read_sdkmanrc(lines, path)
    elif name in ("mise.toml", ".mise.toml"):
        read_mise(tomllib.loads("\n".join(lines)), path)
    elif name == "rust-toolchain.toml":
        read_rust_toolchain_document(tomllib.loads("\n".join(lines)), path)
    elif name == "rust-toolchain":
        if any(line.lstrip(" \t").startswith("[") for line in lines):
            read_rust_toolchain_document(tomllib.loads("\n".join(lines)), path)
        else:
            runtime("rust", first_version_line(lines), path)


def main():
    if len(sys.argv) < 2:
        print("usage: runtime-oracle.py <repo dir> <path>...", file=sys.stderr)
        sys.exit(2)
    repo = sys.argv[1]
    for path in sys.argv[2:]:
        try:
            scan(repo, path)
        except (ValueError, UnicodeDecodeError) as error:
            print(f"runtime oracle: {path}: {error}", file=sys.stderr)
    for record in records:
        print(record)


main()
