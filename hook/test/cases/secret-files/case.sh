# Files with secret-looking base names are never candidates, even when a
# detector matches them. The script is tested with the requirements detector
# widened to every file name, so each file below would otherwise be read; the
# leak-* packages must not appear. Directory names do not matter, and names
# that only contain a secret word (secretary.txt, my-secrets.txt) are read.
# The files are generated because the Kasper repository's .gitignore ignores
# some of them.
script_edit="/^requirements_detect() {\$/,/^}\$/s/if (name ~ .*) print\$/print/"
prepare_repo() {
  local count=0 file
  rm README
  for file in .env .env.local .ENV.production .npmrc .pypirc .netrc .git-credentials .dockercfg .htpasswd \
    credentials credentials.json Credentials.yml secret secrets secret.yaml config/secrets.json secrets.tar.gz \
    server.pem tls.key deep/dir/TLS.KEY id.p12 id.pfx store.jks release.keystore vault.kdbx; do
    count=$((count + 1))
    mkdir -p "$(dirname "$file")"
    printf 'leak-%d==1.0.0\n' "$count" >"$file"
  done
  count=0
  for file in deps.txt secretary.txt my-secrets.txt env.txt npmrc key.txt keystore.txt .env.d/requirements.txt secrets.d/requirements.txt; do
    count=$((count + 1))
    mkdir -p "$(dirname "$file")"
    printf 'kept-%d==1.0.0\n' "$count" >"$file"
  done
}
expect_no_stderr=1
expect_batch_reads=1
