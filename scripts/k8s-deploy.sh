#!/usr/bin/env bash
set -euo pipefail

NAMESPACE="${NAMESPACE:-cinema}"
SKIP_BUILD=false
DISABLE_ES=false

for arg in "$@"; do
  case "$arg" in
    --skip-build) SKIP_BUILD=true ;;
    --disable-es) DISABLE_ES=true ;;
    --namespace=*) NAMESPACE="${arg#*=}" ;;
    *) echo "Unknown option: $arg" >&2; exit 1 ;;
  esac
done

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"

for cmd in minikube kubectl docker helm; do
  command -v "$cmd" >/dev/null 2>&1 || { echo "Error: '$cmd' is required." >&2; exit 1; }
done

echo "==> Checking Minikube status..."
if ! minikube status --format='{{.Host}}' 2>/dev/null | grep -q Running; then
  minikube start --cpus=4 --memory=6144
fi
kubectl config use-context minikube >/dev/null

echo "==> Enabling ingress and metrics-server addons..."
minikube addons enable ingress >/dev/null
minikube addons enable metrics-server >/dev/null

if [ "$SKIP_BUILD" = false ]; then
  echo "==> Configuring Docker to build inside Minikube..."
  eval "$(minikube -p minikube docker-env)"

  SERVICES=(
    api-gateway
    movie-service
    cinema-service
    booking-service
    payment-service
    notification-service
  )

  for svc in "${SERVICES[@]}"; do
    echo "==> Building cinema/${svc}:local ..."
    docker build --build-arg "SERVICE=${svc}" -t "cinema/${svc}:local" "$ROOT_DIR"
  done

  if [ -f "$ROOT_DIR/frontend/Dockerfile" ]; then
    echo "==> Building cinema/frontend:local ..."
    docker build -t "cinema/frontend:local" "$ROOT_DIR/frontend"
  else
    echo "WARN: frontend/Dockerfile not found; skipping frontend build."
  fi
fi

INFRA_EXTRA=()
APP_EXTRA=()
if [ "$DISABLE_ES" = true ]; then
  INFRA_EXTRA+=(--set elasticsearch.enabled=false)
  APP_EXTRA+=(--set services.movie-service.env.ES_ENABLED=false)
fi

echo "==> Deploying cinema-infra Helm chart..."
helm upgrade --install cinema-infra "$ROOT_DIR/infra/helm/cinema-infra" \
  --namespace "$NAMESPACE" --create-namespace \
  -f "$ROOT_DIR/infra/helm/cinema-infra/values-local.yaml" \
  "${INFRA_EXTRA[@]}" \
  --wait --timeout 10m

echo "==> Deploying cinema Helm chart..."
helm upgrade --install cinema "$ROOT_DIR/infra/helm/cinema" \
  --namespace "$NAMESPACE" \
  -f "$ROOT_DIR/infra/helm/cinema/values-local.yaml" \
  "${APP_EXTRA[@]}" \
  --wait --timeout 10m

MINIKUBE_IP="$(minikube ip)"
cat <<EOF

Deployment complete!
Add to /etc/hosts:
  ${MINIKUBE_IP} cinema.localhost api.cinema.localhost auth.cinema.localhost

URLs:
  Frontend:    http://cinema.localhost
  API Gateway: http://api.cinema.localhost
  Keycloak:    http://auth.cinema.localhost
EOF
