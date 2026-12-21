$ErrorActionPreference = 'Stop'

. "$PSScriptRoot\playwright-check-environment.ps1"

function Assert-Equal {
    param(
        [Parameter(Mandatory = $true)]
        [AllowNull()]
        [object]$Actual,
        [Parameter(Mandatory = $true)]
        [AllowNull()]
        [object]$Expected,
        [Parameter(Mandatory = $true)]
        [string]$Message
    )

    if ($Actual -ne $Expected) {
        throw "$Message. Expected '$Expected', got '$Actual'."
    }
}

function Assert-EnvironmentState {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Name,
        [Parameter(Mandatory = $true)]
        [bool]$Present,
        [AllowNull()]
        [string]$Value
    )

    $processEnvironment = [System.Environment]::GetEnvironmentVariables('Process')
    Assert-Equal $processEnvironment.Contains($Name) $Present "$Name presence"
    if ($Present) {
        Assert-Equal ([string]$processEnvironment[$Name]) $Value "$Name value"
    }
}

$names = @('WHARTONTO_E2E_PORT', 'WHARTONTO_E2E_REUSE_EXISTING_SERVER')
$original = @{}
foreach ($name in $names) {
    $original[$name] = @{
        Present = Test-Path "Env:$name"
        Value = [System.Environment]::GetEnvironmentVariable($name, 'Process')
    }
}

try {
    foreach ($name in $names) {
        Remove-Item "Env:$name" -ErrorAction SilentlyContinue
    }

    Invoke-WithPlaywrightCheckEnvironment {
        Assert-EnvironmentState 'WHARTONTO_E2E_PORT' $true '15173'
        Assert-EnvironmentState 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' $true 'false'
    }
    Assert-EnvironmentState 'WHARTONTO_E2E_PORT' $false $null
    Assert-EnvironmentState 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' $false $null

    Set-ProcessEnvironmentValue 'WHARTONTO_E2E_PORT' ''
    Set-ProcessEnvironmentValue 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' ''
    Invoke-WithPlaywrightCheckEnvironment {
        Assert-EnvironmentState 'WHARTONTO_E2E_PORT' $true ''
        Assert-EnvironmentState 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' $true ''
        $env:WHARTONTO_E2E_PORT = '34567'
        $env:WHARTONTO_E2E_REUSE_EXISTING_SERVER = 'true'
    }
    Assert-EnvironmentState 'WHARTONTO_E2E_PORT' $true ''
    Assert-EnvironmentState 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' $true ''

    $emptyFailure = $null
    try {
        Invoke-WithPlaywrightCheckEnvironment {
            Assert-EnvironmentState 'WHARTONTO_E2E_PORT' $true ''
            Assert-EnvironmentState 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' $true ''
            $env:WHARTONTO_E2E_PORT = '45678'
            $env:WHARTONTO_E2E_REUSE_EXISTING_SERVER = 'false'
            throw 'expected empty action failure'
        }
    }
    catch {
        $emptyFailure = $_.Exception.Message
    }
    Assert-Equal $emptyFailure 'expected empty action failure' 'Empty action failure propagation'
    Assert-EnvironmentState 'WHARTONTO_E2E_PORT' $true ''
    Assert-EnvironmentState 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' $true ''

    $env:WHARTONTO_E2E_PORT = '23456'
    $env:WHARTONTO_E2E_REUSE_EXISTING_SERVER = 'true'
    Invoke-WithPlaywrightCheckEnvironment {
        Assert-EnvironmentState 'WHARTONTO_E2E_PORT' $true '23456'
        Assert-EnvironmentState 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' $true 'true'
    }
    Assert-EnvironmentState 'WHARTONTO_E2E_PORT' $true '23456'
    Assert-EnvironmentState 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' $true 'true'

    $failure = $null
    try {
        Invoke-WithPlaywrightCheckEnvironment {
            $env:WHARTONTO_E2E_PORT = '34567'
            $env:WHARTONTO_E2E_REUSE_EXISTING_SERVER = 'false'
            throw 'expected action failure'
        }
    }
    catch {
        $failure = $_.Exception.Message
    }

    Assert-Equal $failure 'expected action failure' 'Action failure propagation'
    Assert-EnvironmentState 'WHARTONTO_E2E_PORT' $true '23456'
    Assert-EnvironmentState 'WHARTONTO_E2E_REUSE_EXISTING_SERVER' $true 'true'
}
finally {
    foreach ($name in $names) {
        if ($original[$name].Present) {
            [System.Environment]::SetEnvironmentVariable($name, $original[$name].Value, 'Process')
        }
        else {
            Remove-Item "Env:$name" -ErrorAction SilentlyContinue
        }
    }
}

Write-Host 'Playwright check environment tests passed.'
