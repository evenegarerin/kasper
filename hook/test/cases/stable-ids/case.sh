# Ids depend only on the technology, not on what else the scan contains:
# branch grown adds dependencies that sort before all others (a new direct
# npm package that express also depends on, a new requirement), and every
# technology of main keeps its id and fields there.
mode="user"
compare_with_rev="grown"
after_commit() {
  git_isolated checkout -q -b grown
  cat >package-lock.json <<'JSON'
{
  "name": "shop",
  "version": "1.0.0",
  "lockfileVersion": 3,
  "requires": true,
  "packages": {
    "": {
      "name": "shop",
      "version": "1.0.0",
      "dependencies": {
        "accepts": "^1.3.8",
        "express": "^4.18.2",
        "lodash": "^4.17.21"
      }
    },
    "node_modules/accepts": {
      "version": "1.3.8"
    },
    "node_modules/express": {
      "version": "4.18.2",
      "dependencies": {
        "accepts": "~1.3.8",
        "debug": "2.6.9"
      }
    },
    "node_modules/debug": {
      "version": "2.6.9"
    },
    "node_modules/lodash": {
      "version": "4.17.21"
    }
  }
}
JSON
  printf 'aiohttp==3.9.5\n' >>requirements.txt
  commit_all_fixed . "grown"
  git_isolated checkout -q main
}
