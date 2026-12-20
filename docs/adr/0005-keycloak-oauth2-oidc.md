# 0005 — Keycloak OAuth2/OIDC with Defense-in-Depth Resource Servers

- **Status**: Accepted
- **Date**: 2026-12-18

## Context and Problem Statement

The platform serves a React SPA (`frontend`) and 5 downstream microservices behind `api-gateway`, with 3 distinct roles (`USER`, `STAFF`, `ADMIN`). Authentication and authorization must be industry-standard, avoid hand-rolled password hashing/JWT signing bugs, and remain secure even if a downstream service is reached directly inside the cluster.

How should we handle identity, authentication, and service-level authorization?

## Decision Drivers

- Standards-compliant OAuth2 / OIDC with Authorization Code + PKCE (S256) for the browser SPA.
- Zero custom auth service maintenance; declarative realm provisioning (`realm-cinema.json`) for reproducible local and Kubernetes setups.
- Defense in depth: downstream microservices must independently verify JWT signatures, issuer, and role claims rather than trusting unverified headers from the gateway.
- Seamless local development and automated testing (direct password grant enabled for k6 load tests and CLI helper `scripts/get-token.ps1`).

## Considered Options

1. **Custom Auth Service** issuing self-signed HS256/RS256 JWTs.
2. **Gateway-only Authentication** forwarding `X-User-Id` / `X-Roles` headers to unprotected internal services.
3. **Keycloak (OIDC/OAuth2)** with RS256 JWKS validation at **both** `api-gateway` and every downstream microservice via `common-lib`'s `ResourceServerAutoConfiguration`.

## Decision Outcome

Chosen option: **Keycloak 26 (`realm: cinema`, public SPA client `cinema-web` with PKCE S256) + Defense-in-Depth OAuth2 Resource Servers** in every Spring service.

- Keycloak advertises a stable public issuer (`KC_HOSTNAME=http://localhost:8180` locally or `http://auth.cinema.localhost` in Minikube), while microservices fetch JWKS over the internal cluster network (`KEYCLOAK_JWK_SET_URI=http://keycloak:8080/...`) and validate `iss` against `KEYCLOAK_ISSUER`.
- `common-lib` extracts `realm_access.roles` into Spring Security `ROLE_<ROLE>` authorities and exposes `CurrentUser` (`userId` = `sub`, `email`, `username`).

### Consequences

- **Good**: No custom password storage, token refresh, or RBAC boilerplate; Keycloak handles login UI, registration, and JWKS rotation out of the box.
- **Good**: Compromising or bypassing `api-gateway` cannot forge identities because every microservice validates the signed JWT independently.
- **Good**: Public vs. protected routes are declared per service via `app.security.public-paths`, keeping security policy close to the owning domain.
- **Bad**: Keycloak adds ~512–768 MB RAM overhead locally and takes ~25–40s to boot; mitigated with startup probes and memory caps.
- **Bad**: Split-horizon URLs (browser uses `localhost:8180` / `auth.cinema.localhost`, containers use `keycloak:8080`) require configuring both `KEYCLOAK_ISSUER` and `KEYCLOAK_JWK_SET_URI` explicitly.
