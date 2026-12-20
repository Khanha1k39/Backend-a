export interface AppEnv {
  apiBaseUrl: string;
  wsUrl: string;
  keycloakUrl: string;
  keycloakRealm: string;
  keycloakClientId: string;
}

const runtime = window.__ENV__ ?? {};

export const env: AppEnv = {
  apiBaseUrl: (runtime.API_BASE_URL || 'http://localhost:8080').replace(/\/+$/, ''),
  wsUrl: runtime.WS_URL || 'ws://localhost:8080/ws/bookings',
  keycloakUrl: (runtime.KEYCLOAK_URL || 'http://localhost:8180').replace(/\/+$/, ''),
  keycloakRealm: runtime.KEYCLOAK_REALM || 'cinema',
  keycloakClientId: runtime.KEYCLOAK_CLIENT_ID || 'cinema-web',
};
