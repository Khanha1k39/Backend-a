<#
.SYNOPSIS
  Stop and remove Cinema Booking local Docker Compose containers.

.EXAMPLE
  ./scripts/dev-down.ps1
  ./scripts/dev-down.ps1 -Volumes
#>
[CmdletBinding()]
param(
    [switch]$Volumes
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

$composeArgs = @(
    "compose",
    "-f", (Join-Path $root "docker-compose.yml"),
    "-f", (Join-Path $root "docker-compose.observability.yml"),
    "--profile", "tools",
    "down", "--remove-orphans"
)
if ($Volumes) {
    $composeArgs += "-v"
}

Write-Host "==> Running: docker $($composeArgs -join ' ')" -ForegroundColor Cyan
& docker @composeArgs
exit $LASTEXITCODE
