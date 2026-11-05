const DEFAULT_HOOK_URL = 'https://kasper.progeek.de/hook/v1.sh';
const DEFAULT_HOOK_SHA256 = 'REPLACE_WITH_RELEASE_HASH';

export const config = {
  // Mocks exist only in the dev server. `import.meta.env.DEV` is a build-time constant, so production
  // builds fold this to `false` and drop the MSW chunk and mock-only UI entirely.
  useMocks: import.meta.env.DEV && import.meta.env.VITE_USE_MOCKS === 'true',
  hookUrl: import.meta.env.VITE_HOOK_URL || DEFAULT_HOOK_URL,
  hookSha256: import.meta.env.VITE_HOOK_SHA256 || DEFAULT_HOOK_SHA256,
} as const;

/** The pre-push snippet shown on the landing page, with the build-time URL and hash filled in. */
export function hookSnippet(url: string = config.hookUrl, hash: string = config.hookSha256): string {
  return `(
  url="${url}"
  expected_hash="${hash}"
  script=$(curl -fsSL "$url")
  actual_hash=$(printf '%s' "$script" | sha256sum | cut -d' ' -f1)
  if [ "$actual_hash" = "$expected_hash" ]; then
    bash -c "$script" kasper-hook "$@"
  else
    echo "failed to run script from: $url, script either didn't load or failed hash check" >&2
    exit 1
  fi
)`;
}

export function gitConfigTokenCommand(token: string): string {
  return `git config --global kasper.token ${token}`;
}
