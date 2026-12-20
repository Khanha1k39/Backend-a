#!/usr/bin/env bash
set -euo pipefail

NAMESPACE="${NAMESPACE:-cinema}"
PURGE=false

for arg in "$@"; do
  case "$arg" in
    --purge) PURGE=true ;;
    --namespace=*) NAMESPACE="${arg#*=}" ;;
    *) echo "Unknown option: $arg" >&2; exit 1 ;;
  esac
done

echo "==> Uninstalling Helm release 'cinema' from namespace '${NAMESPACE}'..."
helm uninstall cinema --namespace "$NAMESPACE" --ignore-not-found

echo "==> Uninstalling Helm release 'cinema-infra' from namespace '${NAMESPACE}'..."
helm uninstall cinema-infra --namespace "$NAMESPACE" --ignore-not-found

if [ "$PURGE" = true ]; then
  echo "==> Deleting PVCs and namespace '${NAMESPACE}'..."
  kubectl delete pvc --all --namespace "$NAMESPACE" --ignore-not-found
  kubectl delete namespace "$NAMESPACE" --ignore-not-found
fi

echo "Cleanup complete."
