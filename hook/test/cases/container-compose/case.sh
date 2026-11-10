# Compose files: services.*.image with ${VAR:-default} defaults, anchors and
# merge keys, flow mappings; .env files are never read, other YAML is not scanned.
expect_batch_reads=1
prepare_repo() {
  printf 'PG_VERSION=99\nREGISTRY=registry.example.com\n' >.env
}
