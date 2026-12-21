if (
    [System.Environment]::OSVersion.Platform -eq [System.PlatformID]::Win32NT -and
    -not ('WhartOnto.ProcessEnvironment' -as [type])
) {
    Add-Type -TypeDefinition @'
using System.Runtime.InteropServices;

namespace WhartOnto {
    public static class ProcessEnvironment {
        [DllImport("kernel32.dll", CharSet = CharSet.Unicode, SetLastError = true)]
        public static extern bool SetEnvironmentVariable(string name, string value);
    }
}
'@
}

function Set-ProcessEnvironmentValue {
    param(
        [Parameter(Mandatory = $true)]
        [string]$Name,
        [Parameter(Mandatory = $true)]
        [AllowEmptyString()]
        [string]$Value
    )

    if (
        $Value -eq '' -and
        [System.Environment]::OSVersion.Platform -eq [System.PlatformID]::Win32NT
    ) {
        if (-not [WhartOnto.ProcessEnvironment]::SetEnvironmentVariable($Name, $Value)) {
            throw "Could not set empty process environment variable $Name"
        }
        return
    }

    Set-Item "Env:$Name" $Value
}

function Invoke-WithPlaywrightCheckEnvironment {
    param(
        [Parameter(Mandatory = $true)]
        [scriptblock]$Action
    )

    $settings = @(
        @{ Name = 'WHARTONTO_E2E_PORT'; Default = '15173' },
        @{ Name = 'WHARTONTO_E2E_REUSE_EXISTING_SERVER'; Default = 'false' }
    )
    $original = @{}

    foreach ($setting in $settings) {
        $name = $setting.Name
        $processEnvironment = [System.Environment]::GetEnvironmentVariables('Process')
        $present = $processEnvironment.Contains($name)
        $original[$name] = @{
            Present = $present
            Value = if ($present) { [string]$processEnvironment[$name] } else { $null }
        }

        if (-not $present) {
            Set-Item "Env:$name" $setting.Default
        }
    }

    try {
        & $Action
    }
    finally {
        foreach ($setting in $settings) {
            $name = $setting.Name
            if ($original[$name].Present) {
                $processEnvironment = [System.Environment]::GetEnvironmentVariables('Process')
                $currentPresent = $processEnvironment.Contains($name)
                $currentValue = if ($currentPresent) { [string]$processEnvironment[$name] } else { $null }
                if (-not $currentPresent -or $currentValue -ne $original[$name].Value) {
                    Set-ProcessEnvironmentValue $name $original[$name].Value
                }
            }
            else {
                Remove-Item "Env:$name" -ErrorAction SilentlyContinue
            }
        }
    }
}
