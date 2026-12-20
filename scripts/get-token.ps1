<#
.SYNOPSIS
  Fetch an OAuth2 access token from Keycloak via Resource Owner Password Grant
  against the `cinema-web` client (directAccessGrantsEnabled=true).

.EXAMPLE
  $TOKEN = ./scripts/get-token.ps1
  $ADMIN_TOKEN = ./scripts/get-token.ps1 -Username admin
  ./scripts/get-token.ps1 -Username user1 -Full
#>
[CmdletBinding()]
param(
    [ValidateSet("user1", "user2", "staff", "admin")]
    [string]$Username = "user1",
    [string]$Password = "",
    [string]$KeycloakUrl = "http://localhost:8180",
    [string]$Realm = "cinema",
    [string]$ClientId = "cinema-web",
    [switch]$Full
)

$ErrorActionPreference = "Stop"
if ([string]::IsNullOrEmpty($Password)) {
    $Password = $Username
}

$tokenUri = "$($KeycloakUrl.TrimEnd('/'))/realms/$Realm/protocol/openid-connect/token"
$body = @{
    grant_type = "password"
    client_id  = $ClientId
    username   = $Username
    password   = $Password
}

try {
    $response = Invoke-RestMethod -Method Post -Uri $tokenUri -ContentType "application/x-www-form-urlencoded" -Body $body
} catch {
    Write-Error "Failed to obtain token from $tokenUri for user '$Username': $_"
    exit 1
}

if ($Full) {
    $response | ConvertTo-Json -Depth 5
} else {
    Write-Output $response.access_token
}
