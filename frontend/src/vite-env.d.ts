/// <reference types="vite/client" />

interface RuntimeEnv {
  API_BASE_URL?: string;
  WS_URL?: string;
  KEYCLOAK_URL?: string;
  KEYCLOAK_REALM?: string;
  KEYCLOAK_CLIENT_ID?: string;
}

declare global {
  interface Window {
    __ENV__?: RuntimeEnv;
  }
}

export {};
