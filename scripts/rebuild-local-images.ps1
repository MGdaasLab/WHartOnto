# Rebuild the locally-built Docker images defined in infra/docker-compose.yml
# (api) and recreate their containers.
#
# Official images (postgres, redis, opensearch) are NOT touched; this only
# rebuilds services that use a `build:` block.
#
# Usage (from repo root / worktree root):
#   .\scripts\rebuild-local-images.ps1              # build + recreate running containers
#   .\scripts\rebuild-local-images.ps1 -NoCache     # force a clean rebuild
#   .\scripts\rebuild-local-images.ps1 -BuildOnly   # build images, do not restart containers
[CmdletBinding()]
param(
    [switch]$NoCache,
    [switch]$BuildOnly
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot

$composeFile = Join-Path $repoRoot 'infra\docker-compose.yml'
$compose = @('compose', '-f', $composeFile, '--profile', 'api')

# Services that declare a `build:` block in docker-compose.yml.
$buildServices = @('api')

# Map service name -> container_name from docker-compose.yml.
$containerNames = @{
    'api' = 'whartonto-api'
}

function Invoke-Docker {
    param([string[]]$Arguments)
    & docker @Arguments
    if ($LASTEXITCODE -ne 0) {
        $joined = $Arguments -join ' '
        throw "docker $joined failed with exit code $LASTEXITCODE"
    }
}

$buildArgs = @('build') + $buildServices
if ($NoCache) { $buildArgs = @('build', '--no-cache') + $buildServices }

Write-Host "==> Building local images: $($buildServices -join ', ')"
Invoke-Docker -Arguments ($compose + $buildArgs)

if ($BuildOnly) {
    Write-Host '==> -BuildOnly set; skipping container restart'
    return
}

# Only recreate containers that are currently running. If the profile has not
# been started yet, `up -d --no-deps` would start the target service without its
# healthy dependencies, so skip services that are not already up.
$recreate = @()
foreach ($svc in $buildServices) {
    $container = $containerNames[$svc]
    $status = $null
    try {
        $status = (docker inspect --format '{{.State.Status}}' $container 2>$null).Trim()
    } catch { }
    if ($status -eq 'running') {
        $recreate += $svc
    } else {
        $state = if ([string]::IsNullOrEmpty($status)) { 'absent' } else { $status }
        Write-Host "==> $svc is not running (state='$state'); start the profile first with:"
        Write-Host "    docker compose -f infra\docker-compose.yml --profile api up -d"
    }
}

if ($recreate.Count -eq 0) {
    Write-Host '==> No running containers to recreate'
    return
}

Write-Host "==> Recreating running containers: $($recreate -join ', ')"
# --no-deps: do not start/recreate dependencies (postgres, redis).
# --force-recreate: pick up the freshly built image.
Invoke-Docker -Arguments ($compose + @('up', '-d', '--no-deps', '--force-recreate') + $recreate)

Write-Host '==> Done. Verify with:'
Write-Host '    docker compose -f infra\docker-compose.yml --profile api ps'
