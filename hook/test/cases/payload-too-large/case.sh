# A scan over the server's 5 MB limit is not sent; the push goes ahead.
prepare_repo() {
  awk 'BEGIN { for (i = 1; i <= 40000; i++) printf "package-with-a-long-name-%05d==1.0.%d\n", i, i }' >requirements.txt
}
expect_exit=0
expect_uploads=0
expect_stderr="kasper: warning: the scan of branch main is too large ("
