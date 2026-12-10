/// <reference types="vite/client" />

interface ImportMetaEnv {
  readonly VITE_PACK_BASE_URL?: string;
  readonly VITE_SYNC_API_BASE_URL?: string;
}

interface ImportMeta {
  readonly env: ImportMetaEnv;
}
