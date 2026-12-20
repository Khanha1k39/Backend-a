import Keycloak from 'keycloak-js';
import { env } from '../config/env';

export const keycloak = new Keycloak({
  url: env.keycloakUrl,
  realm: env.keycloakRealm,
  clientId: env.keycloakClientId,
});

let initPromise: Promise<boolean> | null = null;

/**
 * Ensures Keycloak is initialized exactly once even under React 18 StrictMode.
 */
export function initKeycloak(): Promise<boolean> {
  if (!initPromise) {
    initPromise = keycloak
      .init({
        onLoad: 'check-sso',
        pkceMethod: 'S256',
        silentCheckSsoRedirectUri: `${window.location.origin}/silent-check-sso.html`,
        checkLoginIframe: false,
      })
      .catch((err) => {
        console.warn('Keycloak silent SSO check failed:', err);
        return false;
      });
  }
  return initPromise;
}

/**
 * Returns a valid Bearer token, proactively refreshing it if fewer than 30 seconds remain.
 */
export async function getFreshToken(): Promise<string | undefined> {
  if (!keycloak.authenticated) {
    return undefined;
  }
  try {
    await keycloak.updateToken(30);
    return keycloak.token;
  } catch (err) {
    console.warn('Token refresh failed:', err);
    return undefined;
  }
}
