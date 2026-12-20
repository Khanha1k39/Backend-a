<#
.SYNOPSIS
  Uninstall Cinema Booking Helm releases from Kubernetes (Minikube).

.EXAMPLE
  ./scripts/k8s-destroy.ps1
  ./scripts/k8s-destroy.ps1 -Purge
#>
[CmdletBinding()]
param(
    [string]$Namespace = "cinema",
    [switch]$Purge
)

$ErrorActionPreference = "Stop"

Write-Host "==> Uninstalling Helm release 'cinema' from namespace '$Namespace'..." -ForegroundColor Cyan
helm uninstall cinema --namespace $Namespace --ignore-not-found

Write-Host "==> Uninstalling Helm release 'cinema-infra' from namespace '$Namespace'..." -ForegroundColor Cyan
helm uninstall cinema-infra --namespace $Namespace --ignore-not-found

if ($Purge) {
    Write-Host "==> Deleting PVCs and namespace '$Namespace'..." -ForegroundColor Yellow
    kubectl delete pvc --all --namespace $Namespace --ignore-not-found
    kubectl delete namespace $Namespace --ignore-not-found
}

Write-Host "Cleanup complete." -ForegroundColor Green
