# SwiftPM's own checkouts below .build are not scanned; generated because .build is easy to commit by mistake.
prepare_repo() {
  mkdir -p .build/checkouts/vapor
  printf '{"pins":[{"kind":"remoteSourceControl","location":"https://github.com/leak/leak.git","state":{"version":"1.0.0"}}],"version":2}\n' >.build/checkouts/vapor/Package.resolved
}
expect_stderr="kasper: warning: skipping broken/Package.resolved (swift parser): unsupported Package.resolved version 4"
