# pub's own .dart_tool and .pub-cache directories are not scanned; generated because they are easy to commit by mistake.
prepare_repo() {
  mkdir -p .dart_tool/x .pub-cache/hosted/pub.dev/leak-1.0.0
  printf 'packages:\n  leak:\n    dependency: transitive\n    source: hosted\n    version: "1.0.0"\n' >.dart_tool/x/pubspec.lock
  printf 'name: leak\ndependencies:\n  leak_dependency: 1.0.0\n' >.pub-cache/hosted/pub.dev/leak-1.0.0/pubspec.yaml
}
expect_stderr="kasper: warning: skipping broken/pubspec.lock (pub parser): no packages section"
