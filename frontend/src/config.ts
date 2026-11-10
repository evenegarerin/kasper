export const config = {
  // Mocks exist only in the dev server. `import.meta.env.DEV` is a build-time constant, so production
  // builds fold this to `false` and drop the MSW chunk and mock-only UI entirely.
  useMocks: import.meta.env.DEV && import.meta.env.VITE_USE_MOCKS === 'true',
} as const;

/** The pre-push snippet shown on the landing page, for the hook URL and hash from `GET /api/hook`. */
export function hookSnippet(url: string, hash: string): string {
  return `(
  url="${url}"
  expected_hash="${hash}"

  # 1. Load the script
  if ! script=$(curl -fsSL "$url") || [ -z "$script" ]; then
    echo "kasper-hook: could not load script from: $url" >&2
    exit 1
  fi

  # 2. Verify the hash
  actual_hash=$(printf '%s' "$script" | sha256sum | cut -d' ' -f1)
  if [ "$actual_hash" != "$expected_hash" ]; then
    echo "kasper-hook: hash mismatch for script from: $url" >&2
    echo "  expected: $expected_hash" >&2
    echo "  actual:   $actual_hash" >&2
    exit 1
  fi

  # 3. Run the script
  bash /dev/fd/3 "$@" 3<<EOF
$script
EOF
  status=$?
  if [ "$status" -ne 0 ]; then
    echo "kasper-hook: script from $url failed with exit code $status" >&2
    exit "$status"
  fi
)`;
}

export function gitConfigTokenCommand(token: string): string {
  return `git config --global kasper.token ${token}`;
}
