$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
. "$PSScriptRoot\playwright-check-environment.ps1"
if (-not $env:JAVA_HOME -and (Test-Path 'D:\Program Files\jdk-21.0.8')) {
    $env:JAVA_HOME = 'D:\Program Files\jdk-21.0.8'
}
if (-not $env:MAVEN_HOME -and (Test-Path 'D:\Program Files\apache-maven-3.9.11')) {
    $env:MAVEN_HOME = 'D:\Program Files\apache-maven-3.9.11'
}
if ($env:JAVA_HOME -and ($env:Path -notlike "*$env:JAVA_HOME\bin*")) {
    $env:Path = "$env:JAVA_HOME\bin;$env:Path"
}
if ($env:MAVEN_HOME -and ($env:Path -notlike "*$env:MAVEN_HOME\bin*")) {
    $env:Path = "$env:MAVEN_HOME\bin;$env:Path"
}

function Invoke-CheckedCommand {
    param(
        [Parameter(Mandatory = $true)]
        [string]$WorkingDirectory,
        [Parameter(Mandatory = $true)]
        [string]$FilePath,
        [string[]]$Arguments = @()
    )

    Push-Location $WorkingDirectory
    try {
        & $FilePath @Arguments
        if ($LASTEXITCODE -ne 0) {
            $joinedArguments = $Arguments -join ' '
            throw "Command failed with exit code ${LASTEXITCODE}: ${FilePath} ${joinedArguments}"
        }
    }
    finally {
        Pop-Location
    }
}

function Resolve-NpmCommand {
    $npmCmd = Get-Command npm.cmd -ErrorAction SilentlyContinue
    if ($npmCmd) {
        return $npmCmd.Source
    }

    return (Get-Command npm -ErrorAction Stop).Source
}

function Resolve-MavenTestArguments {
    $arguments = @()

    if (-not $env:DOCKER_HOST -and [System.Environment]::OSVersion.Platform -eq [System.PlatformID]::Win32NT) {
        $env:DOCKER_HOST = 'npipe:////./pipe/docker_engine_linux'
    }

    if ($env:DOCKER_HOST -like 'npipe:*') {
        $arguments += '-Dapi.version=1.40'
    }

    return $arguments + @('test')
}

$npm = Resolve-NpmCommand
$mavenTestArguments = Resolve-MavenTestArguments

Invoke-CheckedCommand $repoRoot 'node' @('scripts/check-encoding.mjs')
Invoke-CheckedCommand $repoRoot 'powershell.exe' @(
    '-NoProfile', '-ExecutionPolicy', 'Bypass',
    '-File', "$repoRoot\scripts\check-shell-eol.ps1"
)
Invoke-CheckedCommand $repoRoot 'powershell.exe' @(
    '-NoProfile', '-ExecutionPolicy', 'Bypass',
    '-File', "$repoRoot\scripts\playwright-check-environment.test.ps1"
)
Invoke-CheckedCommand "$repoRoot\services\api" 'mvn' $mavenTestArguments
Invoke-CheckedCommand "$repoRoot\apps\web" $npm @('test')
Invoke-CheckedCommand "$repoRoot\apps\web" $npm @('run', 'build')

Invoke-WithPlaywrightCheckEnvironment {
    Invoke-CheckedCommand "$repoRoot\apps\web" $npm @('run', 'test:e2e')
}
