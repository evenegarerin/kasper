# A 413 from the server only warns; the push goes ahead.
http_status=413
expect_exit=0
expect_uploads=1
expect_stderr="kasper: warning: the server rejected the scan of branch main as too large (HTTP 413); it was not stored"
