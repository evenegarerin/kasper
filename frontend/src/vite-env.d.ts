/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_USE_MOCKS?: string;
  readonly VITE_HOOK_URL?: string;
  readonly VITE_HOOK_SHA256?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
