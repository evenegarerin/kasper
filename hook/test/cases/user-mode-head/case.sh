# User mode on HEAD with an attached branch, run from a subdirectory, with
# no token configured: prints the payload the hook would send for main.
mode="user"
token="none"
remote_url="https://deploy:not-a-real-secret@github.com/acme/shop.git"
run_dir="repo/services/api"
expect_stderr="kasper: user mode: scanned "
expect_stdout='"externalReferences":[{"type":"vcs","url":"https://github.com/acme/shop.git"}]},"properties":[{"name":"kasper:git:branch","value":"main"},{"name":"kasper:git:commit","value":"'
