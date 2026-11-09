# Hook script interface

The contract every hook script version (`hook/<version>/script.sh`) must implement. It is the part
the pre-push snippet, the backend and users rely on, so versions can't change it on their own.
What a version may change freely is listed at the end.

**MUST** means required; **SHOULD** means expected unless there is a documented reason not to.
Changing this contract in an incompatible way is a new interface version and needs a new snippet.

Interface version: **1** (implemented by `hook/v1/script.sh`).

## 1. Distribution

- Served at `GET /hook/<version>/script.sh`, where `<version>` matches `v[0-9]+`.
- Immutable once released. A change is a new `<version>`; `hook/release.sh` refuses to overwrite.
- A single file. It MUST NOT download or run anything else, and MUST NOT run code from the
  repository it scans.
- Its pinned hash is `sha256` over the file with trailing newlines stripped, the way the snippet
  computes it (`just hook-hash <version>`).

## 2. Runtime requirements

- bash 3.2 or newer, git, a POSIX awk (BWK awk, mawk, busybox or gawk) and standard tools (`sed`,
  `sort`, `tr`, `mktemp`). Hook mode also needs curl.
- MUST work on Linux, macOS and Git Bash on Windows.
- MUST NOT need root, network access other than the upload, or files outside a private temp
  directory, which it removes on exit.

## 3. Modes

The script MUST implement exactly these two modes, selected by its arguments.

### 3.1 Hook mode

```sh
bash -c "$script" kasper-hook <remote-name> <remote-url>
```

- **Input:** git's pre-push lines on stdin, `<local ref> <local sha> <remote ref> <remote sha>`.
- **Selection:** one scan per pushed ref whose remote side is `refs/heads/*`. Tags, other refs and
  deletions (all-zero local sha) are skipped. A commit pushed to several branches is scanned once
  and uploaded once per branch. If nothing is selected, it exits 0 without network access.
- **Reading:** files come from the pushed commit (`git ls-tree` / `git cat-file`), never the
  working tree.
- **Configuration:**

  | Setting | Source |
  |---|---|
  | token | `git config kasper.token`, else `KASPER_TOKEN` |
  | author email | `git config user.email` |
  | server | `KASPER_URL`, default `https://kasper.progeek.de` |

- **Upload:** for each selected branch, `POST $KASPER_URL/api/v1/scans` with
  `Authorization: Bearer <token>`, `Content-Type: application/json` and a body valid against
  `schema/scan-v1.json`. The remote URL is sent without credentials.
- **Size limit:** a body over 5 MB is not sent. Both that and an HTTP 413 answer print a warning,
  and the push goes ahead.

### 3.2 User mode

```sh
bash script.sh --user-mode [<rev>]
curl -fsSL <url>/hook/<version>/script.sh | bash -s -- --user-mode [<rev>]
```

- Scans `<rev>` (default `HEAD`) of the repository in the current directory, using the same code
  as hook mode.
- Prints the exact JSON document hook mode would upload to stdout, and a one-line summary to
  stderr.
- MUST NOT send anything: it never runs curl, never reads stdin and needs no token.
- **Branch:** the current branch when `<rev>` is `HEAD` and HEAD is attached, else `<rev>` as
  given.
- **Remote URL:** `origin`'s URL without credentials. A missing `origin` or `user.email` is printed
  as `""`.

## 4. Output and exit status

- stdout is empty in hook mode and only the JSON document in user mode. Messages go to stderr,
  prefixed `kasper:` (`kasper: warning:` for warnings).
- The script MUST NOT print the token, and MUST strip control characters from text it echoes.

| Exit | Meaning | Effect on push |
|---|---|---|
| 0 | success, nothing to scan, oversized scan or HTTP 413 | goes ahead |
| 1 | missing token or email, git error, unreachable server (20 s timeout), non-2xx answer, commit not scannable | blocked |
| 2 | usage error (wrong arguments) | blocked |
| 130 / 143 | interrupted (INT / TERM) | blocked |

A manifest that can't be parsed is skipped with a warning and is not an error.

## 5. Source rules

- One header comment after the shebang that describes this contract as the version implements
  it, and no other comments (`.claude/rules/hook-script.md`).
- `scanner.version` in the payload is `hook-<version>`, and the User-Agent is
  `kasper-hook/<version>`.

## 6. Conformance

`just hook-test` (`hook/test/run.sh`) checks this contract, with cases for each rule above:

- ref selection and multi-ref pushes
- deletions
- missing token or email
- unreachable or rejecting servers
- 413 and oversized payloads
- credential stripping
- every user-mode case: `user-mode-*`, including that stdin stays unread and no curl runs

A new version MUST pass the contract cases before release.

## What a version may change

- Which project types it recognises, and how it parses them.
- Warning texts, as long as they keep the `kasper:` prefix.
- Its internal structure.

Each of these is reflected in the header comment, in `coverage.md` and in the README table.
