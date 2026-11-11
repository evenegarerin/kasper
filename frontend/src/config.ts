export const config = {
  useMocks: import.meta.env.DEV && import.meta.env.VITE_USE_MOCKS === 'true',
} as const;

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
  bash <(printf '%s' "$script") "$@"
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
