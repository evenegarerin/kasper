# A detached HEAD has no branch name; the rev ("HEAD") is reported instead.
mode="user"
after_commit() {
  git_isolated checkout -q --detach
}
expect_stdout='{"name":"kasper:git:branch","value":"HEAD"}'
expect_stderr="(HEAD): 10 technologies from 1 manifest(s); nothing was sent."
