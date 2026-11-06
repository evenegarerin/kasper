# Outside any git repository the scan fails with exit 1.
mode="user"
run_dir="."
expect_exit=1
expect_stderr="kasper: not inside a git repository"
