# Hook sample test

`just hook-sample [N] [SEED]` measures how well `hook/v1/script.sh` fits real-world projects. It draws
`N` (default 50) random popular GitHub repositories, runs the script in user mode on each and
compares the result with two independent scanners, [Syft](https://github.com/anchore/syft) and
[osv-scanner](https://github.com/google/osv-scanner). The result is a Markdown report in
`hook/sample/reports/<timestamp>-seed<seed>.md`.

It complements `just hook-e2e`. The e2e test checks hand-picked repositories against our own
per-ecosystem oracles and fails on any difference; it is precise but only covers what the script was
built for. The sample test uses random repositories and third-party scanners, so it also shows the
ecosystems and files the script does not support. It is informational: results never fail it. It
exits non-zero only when the harness itself breaks (no Docker, the GitHub search fails, the report
can't be written, a repository's results can't be analysed). A repository that can't be cloned, a
scanner that fails or times out and a script error are recorded in the report and the run goes on.

## Running it

```sh
just hook-sample                 # 50 repositories, random seed (printed)
just hook-sample 5 123456        # 5 repositories with seed 123456
KEEP=1 just hook-sample 20       # keep the clones in hook/sample/.cache/repos/
```

Needs Docker, git and network access. Without a token, GitHub's search API allows 10 requests per
minute and drawing 50 repositories takes 10 to 20 minutes; with `GITHUB_TOKEN` set (any token,
no scopes needed) it allows 30. The token is read from the environment only and passed to the
sampling container by name, never on a command line or into a log.

| Variable | Default | Meaning |
|---|---|---|
| `GITHUB_TOKEN` | unset | GitHub token for the search API |
| `KEEP` | `0` | `1` keeps the clones after the run |
| `KASPER_HOOK_SCRIPT` | `hook/v1/script.sh` | script to test |
| `KASPER_SAMPLE_SNAPSHOT` | today (UTC) | day the population is defined for, `YYYY-MM-DD` |
| `KASPER_SAMPLE_MAX_SIZE_MB` | `2048` | repositories larger than this (GitHub's `size`) are skipped and listed |
| `KASPER_SAMPLE_SCRIPT_TIMEOUT` | `300` | seconds per script run |
| `KASPER_SAMPLE_SCANNER_TIMEOUT` | `900` | seconds per scanner run |
| `KASPER_SAMPLE_CLONE_TIMEOUT` | `900` | seconds per clone |

## Sampling

The population is every repository matching
`stars:>=500 pushed:>=<snapshot - 365 days> archived:false`, created up to the snapshot day (forks
are excluded by GitHub search by default). Nothing is filtered or weighted by language.

GitHub search returns at most 1000 results per query, ranked by its own order. To sample uniformly
from the whole population anyway, `sample.py` picks a uniform random position `i` in
`[0, population)` with Python's `random.Random(seed)` and finds the repository at that position by
bisecting the creation-date range: it counts the first half (`created:a..m`); if `i` is smaller it
continues there, otherwise in the second half with `i` reduced by that count. Once a window holds
at most 1000 repositories it fetches the page with position `i` (sorted by stars). Every repository
therefore has the same chance. Duplicates are drawn again, as are repositories over the size cap,
which are listed in the report. Draws happen one after another, so the first five repositories of
`just hook-sample 50 S` are those of `just hook-sample 5 S`.

Search responses are cached per snapshot day in `hook/sample/.cache/github/<day>/`, so a rerun
with the same seed on the same day (or with `KASPER_SAMPLE_SNAPSHOT` set to that day while the cache
exists) picks exactly the same repositories without new requests. On another day the population
has drifted (stars, pushes) and the same seed gives a different sample.

## Per repository

1. Shallow clone (`--depth 1`, default branch, no tags, Git LFS files left as pointers) into
   `hook/sample/.cache/repos/`, with the user's git config disabled. The commit sha goes into the
   report.
2. `bash hook/v1/script.sh --user-mode` inside the clone on the host, timed, with a timeout.
3. Syft (`scan dir:`, `syft-json`, dev dependencies included, file metadata off) and osv-scanner
   (`scan source -r --offline`, vulnerability matching and call analysis disabled, so only lockfile
   and manifest extraction runs) on the same directory, read-only, with `--network none`.
4. `analyse.py repo` normalises all three outputs and writes `analysis.json`; the clone is
   deleted unless `KEEP=1`.

Raw outputs stay in `hook/sample/.cache/runs/<timestamp>-seed<seed>/repos/<owner>__<name>/`.

## Normalisation

Every package becomes `(ecosystem, name, version)` with OSV ecosystem names. Syft packages are
mapped by purl type (`npm`, `pypi` to `PyPI`, `maven`, `golang` to `Go`, `cargo` to `crates.io`,
`composer` to `Packagist`, `gem` to `RubyGems`, `nuget`, `pub`, `swift` to `SwiftURL`, `cocoapods`,
`hex`, `github` and `githubactions` to `GitHub Actions`, `conan`, ...; other types keep their purl
type), osv-scanner packages by their ecosystem (`Github Actions` as `GitHub Actions`, `Swift` as
`SwiftURL`). Kasper's container images are ecosystem `docker`; its runtimes are
left out because neither reference reports runtimes. Syft packages without a purl (local paths)
and Go's `stdlib`/`toolchain` pseudo-packages are dropped.

Names: PEP 503 for PyPI, lowercase and `_` as `-` for crates.io, `docker.io/library/` stripped for
images, scheme and `.git` stripped for SwiftURL, lowercase `owner/repo` for GitHub Actions (a
sub-path or workflow path after it dropped, like Kasper), lowercase for everything else. Versions:
a leading `v` is stripped for Go, Packagist, npm, crates.io, NuGet, Pub, SwiftURL and GitHub
Actions, the platform suffix for RubyGems, `UNKNOWN` and `*` mean no version. A GitHub Actions ref
counts as a version only when it is a full version (`v4.1.2`): Syft reports the ref as written, and
moving tags (`v4`), branches and commit shas are not exact versions, which Kasper reports without
a version (a sha pin gets the version from its `# v4.1.2` comment, which Syft doesn't read).

The repository's own packages (names declared in its `package.json`, `pyproject.toml`,
`setup.cfg`, `Cargo.toml`, `composer.json`, `go.mod`, `pubspec.yaml` and gemspecs) and path-like
names (npm workspace links like `..`, Go `replace` targets like `../api`) are dropped on all sides:
Syft lists the root project of a lockfile and local replacements, Kasper does not.

Known reference quirk: osv-scanner reports the lower bound of a requirements range (`foo>=1.2`) as
the version `1.2`. Kasper reports ranged requirements without a version, so such packages match
by name but count as missed in exact recall.

## Metrics

The reference is the union of Syft and osv-scanner. If one scanner fails, the other alone is the
reference for that repository; if both fail, the repository is left out of the recall figures.

- **Exact recall:** reference `(ecosystem, name, version)` triples with a version that Kasper also
  reports. **By name:** reference `(ecosystem, name)` pairs that Kasper reports with any or no
  version. Each is given as the mean over repositories (every repository counts the same) and pooled
  over all packages (big lockfiles dominate).
- **Scopes:** *all*; *without GitHub Actions* (the `uses:` references of workflows and
  `action.yml` files, which dominate small repositories); *supported* (npm, PyPI, Maven, Go, crates.io, Packagist,
  RubyGems, NuGet, GitHub Actions, docker); *in scope* (supported, and found at least once outside the directories
  Kasper ignores by design: `node_modules`, `vendor`, `third_party`, `testdata`, `test/fixtures`, ...).
- **Applicability:** of the repositories where the references find packages other than GitHub
  Actions, the share where Kasper finds at least one package. Repositories where the references
  find nothing are counted separately, with how often Kasper still finds something there.
- **Complete:** the share of those repositories where Kasper finds at least 95% of the reference
  packages, exact and by name.
- **Overlap with each scanner:** the same recall against Syft alone and osv-scanner alone, and how
  much the two agree.
- **Only in Kasper:** packages neither reference reports (Gradle and Maven declarations, Dockerfile
  images, manifests without lockfiles). Not errors: the references miss things too.
- **Per ecosystem:** reference names, matches and recall per ecosystem.
- **Files the references parsed that Kasper does not:** reference package locations (Syft
  `locations`, osv-scanner `source.path`) that no Kasper component names in its
  `evidence.occurrences[].location`, grouped
  by file name, with the number of reference packages Kasper missed from them. This is the list of
  what to support next.
- **Script runtime:** p50, p95, max, the slowest repositories, errors and timeouts.
- **coverage.md:** the headline estimates are read from `coverage.md` and shown next to the
  measured applicability and completeness.

## Files

- `run.sh`: driver (bash on the host, like `hook/e2e/run.sh`).
- `sample.py`: GitHub search and sampling.
- `analyse.py`: normalisation, per-repository analysis and the report.
- `python.Dockerfile`: pinned Python image for both, with `packageurl-python`.

Scanner images are pinned by tag and digest in `run.sh`; to update one, pull the new tag, put its
digest from `docker image inspect -f '{{index .RepoDigests 0}}'` into `run.sh` and check that the
flags still work (osv-scanner's plugin names change between releases).
