#!/bin/sh
set -eu

cat <<EOF > /usr/share/nginx/html/env-config.js
window.__ENV__ = {
  API_BASE_URL: "${API_BASE_URL:-http://localhost:8080}",
  WS_URL: "${WS_URL:-ws://localhost:8080/ws/bookings}",
  KEYCLOAK_URL: "${KEYCLOAK_URL:-http://localhost:8180}",
  KEYCLOAK_REALM: "${KEYCLOAK_REALM:-cinema}",
  KEYCLOAK_CLIENT_ID: "${KEYCLOAK_CLIENT_ID:-cinema-web}"
};
EOF
