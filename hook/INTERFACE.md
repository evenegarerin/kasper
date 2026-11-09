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

**Scan document.** A JSON object valid against `schema/scan-v1.json`:

- `scanner.version` is `hook-<version>`.
- `repository.remoteUrl` never contains `user:password@`.
- The technology graph is built from the files of the commit (its git tree), never from the
  working tree.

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
- **exit 0** when every upload got a 2xx answer, or got 413, or was not sent because it is over
  5 MB. The last two print a warning.
- **exit 1** when:
  - the token or email is missing,
  - a git command fails,
  - the server is unreachable (20 s timeout),
  - the server answers non-2xx other than 413.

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
