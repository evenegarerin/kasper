# Branches are chosen by the remote ref; the local side may be anything
# (HEAD, a bare sha). Tags and other remote namespaces are skipped. Both
# branches point at the same commit, which is scanned once.
push="HEAD refs/heads/feature/x
@commit refs/heads/detached
refs/heads/main refs/tags/t1
refs/heads/main refs/for/main
refs/tags/v1 refs/heads/from-tag"
expect_uploads=3
expect_branches="feature/x detached from-tag"
expect_ls_tree_calls=1
expect_no_stderr=1

expect_batch_reads=1
