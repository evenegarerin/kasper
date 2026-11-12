# Hook script interface

What every hook script version (`hook/<version>/script.sh`) does: its operations, their inputs
and their results. How the script is implemented, distributed or installed is not part of it.

Interface version: **1**.

```text
interface KasperHook {
    hook(remoteName, remoteUrl)  stdin: pre-push lines  ->  uploads, exit status
    userMode(rev = "HEAD")                              ->  scan JSON on stdout, exit status
}
```

The first argument selects the operation: `--user-mode` selects `userMode`, anything else
`hook`. The two operations share one scan: for the same commit, branch, remote URL and email they
produce the same document.

## Shared types

**Scan document.** One JSON object per scanned branch, exactly this shape. The machine-readable
schema is `schema/scan-v1.json`; where this text and the schema differ, both are wrong and must be
fixed together.

```text
ScanDocument {
    schemaVersion: 1
    scanner:      { version: "hook-<version>", os?: string, arch?: string }
    author:       { email: string }                  // git config user.email
    repository:   { remoteUrl: string, branch: string, commit: string }
    technologies: Technology[]                       // may be empty
}

Technology {
    id:         string        // unique within the document
    kind:       "package" | "container-image" | "runtime"
    ecosystem:  string        // see table below
    name:       string        // see table below
    version?:   string        // the exact version in use, see rules
    purl?:      string        // packages only, e.g. pkg:npm/express@4.18.2
    direct?:    boolean       // declared by the repository itself (true) or pulled in (false)
    source?:    string        // repository-relative path of the file it was found in
    dependsOn?: string[]      // ids of other technologies in this document
}
```

These are the only top-level fields; there are no other top-level arrays such as languages,
files or edges. Dependency edges are expressed only through `dependsOn`.

| kind | ecosystem | name | version |
|---|---|---|---|
| `package` | the OSV ecosystem: `npm`, `PyPI`, `Maven`, `Go`, `crates.io`, `Packagist`, `RubyGems`, `NuGet`, `SwiftURL`, `Pub`, `GitHub Actions` | the package name in that ecosystem; Maven as `groupId:artifactId`, Packagist as lowercase `vendor/name`, NuGet as the package id as written, SwiftURL as the repository URL without scheme, user info, port and `.git`, host lowercase and path as written (`github.com/apple/swift-nio`), Pub as the lowercase package name, GitHub Actions as the lowercase `owner/repo` of the action or reusable workflow (`actions/checkout`, without a sub-path or workflow path) | the resolved package version; Packagist without a leading `v`, RubyGems without a platform suffix; GitHub Actions only when the `uses:` ref is a full version tag (`v4.1.2`) or a commit sha with a version comment on the same line (`@<sha> # v4.1.2`), without a leading `v`; a moving tag (`v4`, `v4.1`), branch or bare sha gives no version |
| `container-image` | `docker` | the image reference without tag or digest (`node`, `ghcr.io/acme/app`) | the tag, `latest` if none |
| `runtime` | `runtime` | the endoflife.date product: `nodejs`, `python`, `go`, `java`, `dotnetfx`, … | the version as declared (`18`, `3.12`, `21`) |

Rules for the content:

- **Exact versions only.** A version is what is actually installed or used: from a lockfile, an
  exact pin (`==1.2.3`, `<version>1.2.3</version>`) or a resolved property. A range or
  constraint (`^4.18.0`, `>=2`, `~> 7.1`, `[1.0,2.0)`) is never sent as a version: the
  technology is reported without `version`, or left out. Unresolvable placeholders (`${x}`,
  `$VAR`) count as no version.
- **One node per technology.** The same kind, ecosystem, name and version found in several files
  is one node; `direct` is true if any occurrence is direct.
- **Only these kinds of facts.** No languages, frameworks, categories, file lists or other
  inferred metadata. A technology is reported only if it has a name in one of the ecosystems
  above.
- **Source of truth.** Everything comes from the files of the commit (its git tree), never from
  the working tree. Files under dependency or vendored directories (`node_modules`, `vendor`, …)
  and test fixtures (`testdata`, `test/fixtures`) are ignored. The contents of environment and
  secret files (`.env*` and the like) are never read.
- `repository.remoteUrl` never contains `user:password@`.

**Size limits.** The schema caps every string and array; lengths count Unicode characters. The
server answers a document over any of these limits with 413, like a body over 5 MB.

| Field | At most |
|---|---|
| `technologies` | 50000 entries |
| `dependsOn` | 10000 entries per technology |
| `id`, `purl`, each `dependsOn` entry | 2048 characters |
| `source` | 4096 characters |
| `name` | 400 characters |
| `version` | 128 characters |
| `kind`, `ecosystem` | 32 characters |
| `repository.remoteUrl`, `repository.branch` | 512 characters |
| `repository.commit`, `scanner.version`, `scanner.os`, `scanner.arch` | 64 characters |
| `author.email` | 254 characters |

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
   `Authorization: Bearer <token>` and `Content-Type: application/json`, and the scan document as
   the body.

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
| remote URL | `origin`'s URL, `""` if there is none |
| author email | `git config user.email`, `""` if unset |

**Behaviour.** Builds the scan document for the commit. It sends nothing: no network access, it
doesn't read stdin and it needs no token.

**Results.**

- **stdout** is exactly the scan document `hook` would upload for that commit and branch.
- **stderr** gets a one-line summary and any warnings.
- **exit 0** on success, **exit 1** when the commit can't be resolved or scanned.
