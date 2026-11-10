# Unparseable runtime files are skipped with a warning; the others still count.
expect_stderr="kasper: warning: skipping mise/mise.toml (runtime parser): invalid TOML: expected a value on line 2
kasper: warning: skipping rust/rust-toolchain.toml (runtime parser): invalid TOML: duplicate key on line 3
kasper: warning: skipping package.json (runtime parser): invalid JSON:
kasper: warning: skipping web/package.json (runtime parser): invalid JSON: the file is empty"
