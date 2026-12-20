<#
.SYNOPSIS
  Build/test Maven modules inside Docker (no local JDK/Maven needed).
  The repo is COPIED into the container, so several builds can run in parallel safely
  (no shared target/ folders). Testcontainers works through the host Docker socket.

.EXAMPLE
  ./scripts/mvn-docker.ps1 -Modules booking-service -Goals "verify" -Volume cinema-m2-booking
  ./scripts/mvn-docker.ps1 -Modules "movie-service,cinema-service" -Goals "package -DskipTests"
#>
param(
    [Parameter(Mandatory = $true)][string]$Modules,
    [string]$Goals = "verify",
    [string]$Volume = "cinema-m2"
)
$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path

$inner = "mkdir -p /w && cd /src && tar --exclude='./frontend' --exclude='./.git' --exclude='*/target' --exclude='*/node_modules' --exclude='./infra' --exclude='./load-test' -cf - . | tar -xf - -C /w && cd /w && mvn -B -ntp -pl $Modules -am $Goals"

docker run --rm `
    -v "${root}:/src:ro" `
    -v "${Volume}:/root/.m2" `
    -v //var/run/docker.sock:/var/run/docker.sock `
    -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal `
    -e TESTCONTAINERS_RYUK_DISABLED=true `
    maven:3.9-eclipse-temurin-21 bash -c $inner
exit $LASTEXITCODE
