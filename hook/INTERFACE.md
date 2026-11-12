# Hook script interface

What every hook script version (`hook/<version>/script.sh`) does: its operations, their inputs
and their results. How the script is implemented, distributed or installed is not part of it.

Interface version: **1**. Document format: **CycloneDX 1.6** JSON (the Kasper profile below).

```text
interface KasperHook {
    hook(remoteName, remoteUrl)  stdin: pre-push lines  ->  uploads, exit status
    userMode(rev = "HEAD")                              ->  scan BOM on stdout, exit status
}
```

The first argument selects the operation: `--user-mode` selects `userMode`, anything else
`hook`. The two operations share one scan: for the same commit, branch, remote URL and email they
produce the same document.

## Shared types

**Scan document.** One CycloneDX 1.6 JSON BOM per scanned branch, following the Kasper profile
below. The interface was changed to this format in place and is still interface version 1; the
earlier scan-v1 document (`schemaVersion: 1`, `technologies`) is no longer produced.

The document is a single JSON object, its fields in exactly this order, optional fields left out
when empty, one component per line and one dependency entry per line:

```text
{"bomFormat":"CycloneDX","specVersion":"1.6","version":1,"metadata":{"tools":{"components":[{"type":"application","name":"kasper-hook","version":"v1"}]},"authors":[{"email":"<author email>"}],"component":{"type":"application","bom-ref":"kasper:repository","name":"<repo name>","externalReferences":[{"type":"vcs","url":"<remote URL>"}]},"properties":[{"name":"kasper:git:branch","value":"<branch>"},{"name":"kasper:git:commit","value":"<commit sha>"},{"name":"kasper:scanner:os","value":"<os>"},{"name":"kasper:scanner:arch","value":"<arch>"}]},"components":[
{"bom-ref":"<id>","type":"<type>","group":"<group>","name":"<name>","version":"<version>","purl":"<purl>","evidence":{"occurrences":[{"location":"<source path>"}]}},
...
],"dependencies":[
{"ref":"kasper:repository","dependsOn":["<direct ref>",...]},
{"ref":"<parent ref>","dependsOn":["<child ref>",...]},
...
]}
```

There is no `serialNumber` and no `metadata.timestamp`: the same commit, branch, remote URL and
email always give the same bytes. An empty scan has `"components":[]` and only the root entry in
`dependencies`, with an empty `dependsOn`.

**Repository (`metadata`).**

- `metadata.tools.components` names the hook: `kasper-hook`, version `v<interface version>`.
- `authors` holds the author email (`git config user.email`); left out when the email is empty.
- `metadata.component` is the repository, always with `bom-ref` `kasper:repository`. Its `name` is
  the last path segment of the remote URL (credentials removed, trailing `/` and a trailing
  `.git` dropped; for `host:path` URLs without a `/` the part after the last `:`), or
  `repository` when there is no remote URL. `externalReferences` holds the remote URL as a `vcs`
  reference and is left out when the remote URL is empty. The remote URL never contains
  `user:password@`.
- `properties`: `kasper:git:branch` and `kasper:git:commit` are always present;
  `kasper:scanner:os` and `kasper:scanner:arch` (the scanning machine, e.g. `linux`, `amd64`) are
  left out when unknown.

**Technologies (`components`).** One component per technology, sorted by `bom-ref` (byte order).

| Field | Content |
|---|---|
| `bom-ref` | the technology id, unique within the document and stable across scans: the purl when it identifies the package, `runtime:<name>@<version>` for runtimes, else `<kind>:<ecosystem>:<name>@<version>` (each part percent-encoded like a purl segment, `@<version>` left out without a version) |
| `type` | `library` for a package, `container` for a container image, `platform` for a runtime |
| `group` | see the name split below; left out when there is none |
| `name` | see the name split below |
| `version` | the exact version in use, see the rules; left out when there is none |
| `purl` | packages only, e.g. `pkg:npm/express@4.18.2`; container images and runtimes have none |
| `evidence.occurrences[0].location` | the repository-relative path of the first file the technology was found in; `evidence` is left out when there is none |

The technology's ecosystem name (the table below) is split into `group` and `name`:

- Maven: `groupId:artifactId` is split at the first `:` into group and name.
- npm, Go, Packagist, SwiftURL, GitHub Actions: split at the last `/` when the name contains one
  (`@babel/core` gives group `@babel`, name `core`; `github.com/x/y` gives `github.com/x`, `y`).
- docker, runtimes, PyPI, crates.io, RubyGems, NuGet, Pub: never split.

A split happens only when both parts are non-empty. Joining `group + ":" + name` (Maven) or
`group + "/" + name` (the others) gives back exactly the ecosystem name. The ecosystem itself is
not a field: for a `library` it is given by the purl type (`npm`, `golang` for Go, `pypi` for
PyPI, `maven`, `cargo` for crates.io, `composer` for Packagist, `gem` for RubyGems, `nuget`,
`swift` for SwiftURL, `pub`, `githubactions` for GitHub Actions); a `container` is `docker`, a
`platform` is a runtime.

**Dependencies.**

- The first entry is always `{"ref":"kasper:repository","dependsOn":[...]}`. It lists every
  component the repository declares itself (a direct dependency), sorted by byte order and
  unique, and is an empty array when there is none. Components pulled in by others, or whose
  directness is unknown, are not listed there.
- Then one entry per component that depends on others, in component order, with the sorted,
  unique `bom-ref`s of its children. A component never depends on itself, and every ref names a
  component of the document. Components without children have no entry.

| kind (`type`) | ecosystem | name | version |
Rules for the content:

- **Exact versions only.** A version is what is actually installed or used: from a lockfile, an
  exact pin (`==1.2.3`, `<version>1.2.3</version>`) or a resolved property. A range or
  constraint (`^4.18.0`, `>=2`, `~> 7.1`, `[1.0,2.0)`) is never sent as a version: the
  technology is reported without `version`, or left out. Unresolvable placeholders (`${x}`,
  `$VAR`) count as no version.
- **One component per technology.** The same kind, ecosystem, name and version found in several
  files is one component; it is direct (listed under `kasper:repository`) if any occurrence is
  direct.
- **Only these kinds of facts.** No languages, frameworks, categories, file lists or other
  inferred metadata. A technology is reported only if it has a name in one of the ecosystems
  above.
- **Source of truth.** Everything comes from the files of the commit (its git tree), never from
  the working tree. Files under dependency or vendored directories (`node_modules`, `vendor`, …)
  and test fixtures (`testdata`, `test/fixtures`) are ignored. The contents of environment and
  secret files (`.env*` and the like) are never read.

**Size limits.** Lengths count Unicode characters. The server answers a document over any of
these limits with 413.

| Field | At most |
|---|---|
| `components` | 50000 entries |
| `dependsOn` | 10000 entries per dependency entry |
| `bom-ref`, `purl`, each dependency ref | 2048 characters |
| `location` | 4096 characters |
| `group` and `name` joined | 400 characters |
| `version` | 128 characters |
| remote URL, branch | 512 characters |
| commit, tool name and version | 64 characters |
| email | 254 characters |
| body | 5 MB |

The `kasper:scanner:os` and `kasper:scanner:arch` values are not on this list: the server neither
stores nor checks them.

An ecosystem that isn't listed here (for example Hex, Hackage or CocoaPods) needs an interface update
first, so the backend knows how to match it.

**Messages.** Written only to stderr, as `kasper: <text>` or `kasper: warning: <text>`. They never
contain the token or control characters.

**Exit status.**

| Status | Meaning |
|---|---|
| 0 | success |
| 1 | failure (configuration, git, network or server error, commit not scannable) |
| 2 | wrong arguments |
| 130 / 143 | interrupted (INT / TERM) |

A file that can't be parsed is skipped with a warning and is not a failure.

## `hook(remoteName, remoteUrl)`

Arguments: exactly two, `<remote-name> <remote-url>`. Any other number of arguments is exit 2.

**Inputs.**

| Input | Source |
|---|---|
| refs | stdin, lines of `<local ref> <local sha> <remote ref> <remote sha>` |
| token | `git config kasper.token`, else env `KASPER_TOKEN` |
| author email | `git config user.email` |
| server | env `KASPER_URL`, default `https://kasper.progeek.de` |

**Behaviour.**

1. **Selection:** selects every ref whose remote ref is `refs/heads/*` and whose local sha is not
   all zeros. A commit selected for several branches is scanned once.
2. **Nothing selected:** exit 0, with no network access and no token or email needed.
3. **Upload:** for each selected branch, `POST <server>/api/v1/scans` with headers
   `Authorization: Bearer <token>` and `Content-Type: application/vnd.cyclonedx+json`, and the
   scan document as the body.

**Results.**

- **stdout** stays empty.
- **exit 0** when every upload got a 2xx answer, or got 413 (over 5 MB or over a size limit of the
  scan document), or was not sent because it is over 5 MB. The last two print a warning.
- **exit 1** when:
  - the token or email is missing,
  - a git command fails,
  - the server is unreachable (20 s timeout),
  - the server answers non-2xx other than 413, including 429 when the token sent too many scans
    or the server is busy with other scans.

## `userMode(rev = "HEAD")`

Arguments: `--user-mode [<rev>]`. More than one `<rev>` is exit 2.

**Inputs.**

| Input | Source |
|---|---|
| commit | `<rev>`, resolved in the repository of the current directory |
| branch | the current branch when `<rev>` is `HEAD` and HEAD is attached, else `<rev>` as given |
| remote URL | `origin`'s URL; none if there is no `origin` |
| author email | `git config user.email`; none if unset |

**Behaviour.** Builds the scan document for the commit. It sends nothing: no network access, it
doesn't read stdin and it needs no token.

**Results.**

- **stdout** is exactly the scan document `hook` would upload for that commit and branch.
- **stderr** gets a one-line summary and any warnings.
- **exit 0** on success, **exit 1** when the commit can't be resolved or scanned.
