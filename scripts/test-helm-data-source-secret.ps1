param(
    [string]$HelmPath = "helm",
    [string]$ChartPath = (Join-Path $PSScriptRoot "..\infra\helm\whartonto")
)

$ErrorActionPreference = "Stop"

function Invoke-HelmCapture {
    param([string[]]$Arguments)

    $output = & $HelmPath @Arguments 2>&1 | Out-String
    return [pscustomobject]@{
        ExitCode = $LASTEXITCODE
        Output = $output
    }
}

$missing = Invoke-HelmCapture @("template", "whartonto", $ChartPath)
if ($missing.ExitCode -eq 0) {
    throw "Expected helm template to reject an empty dataSourceSecret.existingSecret"
}
if ($missing.Output -notmatch "dataSourceSecret\.existingSecret is required") {
    throw "Missing configuration failed for an unexpected reason: $($missing.Output)"
}

$rendered = Invoke-HelmCapture @(
    "template", "whartonto", $ChartPath,
    "--set-string", "dataSourceSecret.existingSecret=test-data-source-secret"
)
if ($rendered.ExitCode -ne 0) {
    throw "Configured chart did not render: $($rendered.Output)"
}

$secretRefPattern = '(?ms)- name: WHARTONTO_DATA_SOURCE_SECRET_KEY\s+valueFrom:\s+secretKeyRef:\s+name: "?test-data-source-secret"?\s+key: "?WHARTONTO_DATA_SOURCE_SECRET_KEY"?'
if ($rendered.Output -notmatch $secretRefPattern) {
    throw "API Deployment does not render the expected secretKeyRef"
}
if ($rendered.Output -match '(?ms)- name: WHARTONTO_DATA_SOURCE_SECRET_KEY\s+value:') {
    throw "API Deployment still renders the master key as a literal value"
}

$lint = Invoke-HelmCapture @(
    "lint", $ChartPath,
    "--set-string", "dataSourceSecret.existingSecret=test-data-source-secret"
)
if ($lint.ExitCode -ne 0) {
    throw "helm lint failed: $($lint.Output)"
}

$readme = Get-Content -Raw (Join-Path $ChartPath "README.md")
foreach ($requiredText in @(
    "whartonto-data-source-master-key",
    "WHARTONTO_DATA_SOURCE_SECRET_KEY",
    "RandomNumberGenerator",
    "kubectl rollout status"
)) {
    if ($readme -notmatch [regex]::Escape($requiredText)) {
        throw "README is missing required Secret lifecycle guidance: $requiredText"
    }
}

Write-Host "Helm data-source Secret reference checks passed."
