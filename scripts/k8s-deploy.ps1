<#
.SYNOPSIS
  Build local images into Minikube and deploy Cinema Booking via Helm (infra + app).

.EXAMPLE
  ./scripts/k8s-deploy.ps1
  ./scripts/k8s-deploy.ps1 -SkipBuild -DisableElasticsearch
#>
[CmdletBinding()]
param(
    [string]$Namespace = "cinema",
    [switch]$SkipBuild,
    [switch]$DisableElasticsearch
)

$ErrorActionPreference = "Stop"
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

foreach ($cmd in @("minikube", "kubectl", "docker", "helm")) {
    if (-not (Get-Command $cmd -ErrorAction SilentlyContinue)) {
        throw "Required CLI '$cmd' not found in PATH. Please install it first."
    }
}

Write-Host "==> Verifying Minikube cluster status..." -ForegroundColor Cyan
$status = minikube status --format='{{.Host}}' 2>$null
if ($status -ne "Running") {
    Write-Host "Starting Minikube (4 CPUs, 6144 MB RAM)..." -ForegroundColor Yellow
    minikube start --cpus=4 --memory=6144
}

kubectl config use-context minikube | Out-Null

Write-Host "==> Enabling Minikube ingress and metrics-server addons..." -ForegroundColor Cyan
minikube addons enable ingress | Out-Null
minikube addons enable metrics-server | Out-Null

if (-not $SkipBuild) {
    Write-Host "==> Pointing Docker CLI at Minikube's Docker daemon..." -ForegroundColor Cyan
    & minikube -p minikube docker-env --shell powershell | Invoke-Expression

    $services = @(
        "api-gateway",
        "movie-service",
        "cinema-service",
        "booking-service",
        "payment-service",
        "notification-service"
    )

    Push-Location $root
    try {
        foreach ($svc in $services) {
            Write-Host "==> Building cinema/${svc}:local ..." -ForegroundColor Cyan
            docker build --build-arg "SERVICE=$svc" -t "cinema/${svc}:local" .
            if ($LASTEXITCODE -ne 0) { throw "Docker build failed for $svc" }
        }

        if (Test-Path (Join-Path $root "frontend\Dockerfile")) {
            Write-Host "==> Building cinema/frontend:local ..." -ForegroundColor Cyan
            docker build -t "cinema/frontend:local" ./frontend
            if ($LASTEXITCODE -ne 0) { throw "Docker build failed for frontend" }
        } else {
            Write-Warning "frontend/Dockerfile not found; skipping frontend image build."
        }
    } finally {
        Pop-Location
    }
}

$infraArgs = @(
    "upgrade", "--install", "cinema-infra", (Join-Path $root "infra/helm/cinema-infra"),
    "--namespace", $Namespace, "--create-namespace",
    "-f", (Join-Path $root "infra/helm/cinema-infra/values-local.yaml"),
    "--wait", "--timeout", "10m"
)
if ($DisableElasticsearch) {
    $infraArgs += @("--set", "elasticsearch.enabled=false")
}

Write-Host "==> Deploying cinema-infra Helm chart..." -ForegroundColor Cyan
& helm @infraArgs
if ($LASTEXITCODE -ne 0) { throw "Helm install failed for cinema-infra" }

$appArgs = @(
    "upgrade", "--install", "cinema", (Join-Path $root "infra/helm/cinema"),
    "--namespace", $Namespace,
    "-f", (Join-Path $root "infra/helm/cinema/values-local.yaml"),
    "--wait", "--timeout", "10m"
)
if ($DisableElasticsearch) {
    $appArgs += @("--set", "services.movie-service.env.ES_ENABLED=false")
}

Write-Host "==> Deploying cinema Helm chart..." -ForegroundColor Cyan
& helm @appArgs
if ($LASTEXITCODE -ne 0) { throw "Helm install failed for cinema" }

$minikubeIp = (minikube ip).Trim()
Write-Host ""
Write-Host "Deployment complete!" -ForegroundColor Green
Write-Host "Add this line to C:\Windows\System32\drivers\etc\hosts (as Administrator):" -ForegroundColor Yellow
Write-Host "  $minikubeIp cinema.localhost api.cinema.localhost auth.cinema.localhost"
Write-Host ""
Write-Host "If using Docker driver on Windows, run 'minikube tunnel' in a separate elevated terminal and map to 127.0.0.1 instead." -ForegroundColor Gray
Write-Host "URLs:" -ForegroundColor Cyan
Write-Host "  Frontend:    http://cinema.localhost"
Write-Host "  API Gateway: http://api.cinema.localhost"
Write-Host "  Keycloak:    http://auth.cinema.localhost"
