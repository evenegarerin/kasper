push="refs/heads/main refs/heads/main
refs/tags/v1.0.0 refs/tags/v1.0.0
(delete) refs/heads/gone
refs/heads/main refs/heads/release"
expect_uploads=2
expect_branches="main release"
expect_no_stderr=1
expect_ls_tree_calls=1

expect_batch_reads=1
