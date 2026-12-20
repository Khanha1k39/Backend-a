<#
.SYNOPSIS
  Start the Cinema Booking local Docker Compose stack.

.EXAMPLE
  ./scripts/dev-up.ps1
  ./scripts/dev-up.ps1 -Build -Observability -Tools
  ./scripts/dev-up.ps1 -InfraOnly
#>
[CmdletBinding()]
param(
    [switch]$Build,
    [switch]$Observability,
    [switch]$Tools,
    [switch]$InfraOnly
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

$composeFiles = @("-f", (Join-Path $root "docker-compose.yml"))
if ($Observability) {
    $composeFiles += @("-f", (Join-Path $root "docker-compose.observability.yml"))
}

$composeArgs = @("compose") + $composeFiles
if ($Tools) {
    $composeArgs += @("--profile", "tools")
}
$composeArgs += @("up", "-d")
if ($Build) {
    $composeArgs += "--build"
}
if ($InfraOnly) {
    $composeArgs += @("postgres", "redis", "kafka", "keycloak", "elasticsearch", "mongo", "mailpit")
    if ($Tools) { $composeArgs += "kafka-ui" }
}

Write-Host "==> Running: docker $($composeArgs -join ' ')" -ForegroundColor Cyan
& docker @composeArgs
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host ""
Write-Host "Cinema Booking stack is starting!" -ForegroundColor Green
Write-Host "  Frontend:     http://localhost:3000"
Write-Host "  API Gateway:  http://localhost:8080"
Write-Host "  Keycloak:     http://localhost:8180  (admin/admin; demo users: user1, user2, staff, admin)"
Write-Host "  Mailpit UI:   http://localhost:8025"
if ($Tools) {
    Write-Host "  Kafka UI:     http://localhost:8090"
}
if ($Observability) {
    Write-Host "  Grafana:      http://localhost:3001  (admin/admin)"
    Write-Host "  Prometheus:   http://localhost:9091"
    Write-Host "  Loki:         http://localhost:3100"
    Write-Host "  Tempo:        http://localhost:3200"
}
