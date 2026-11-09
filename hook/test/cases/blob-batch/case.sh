# The manifests of a commit come from one git cat-file --batch call and are
# cut out of its output by size: two paths with the same blob, an empty file,
# a file without a final newline and one ending in blank lines (CRLF) must
# each be read exactly.
expect_no_stderr=1
expect_batch_reads=1
