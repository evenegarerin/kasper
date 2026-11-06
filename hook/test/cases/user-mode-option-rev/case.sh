# A rev that looks like an option is rejected, never passed to git as one.
mode="user"
user_args=("--output=x")
expect_exit=1
expect_stderr="kasper: not a commit: --output=x"
expect_no_file="repo/x"
