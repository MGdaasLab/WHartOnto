[CmdletBinding()]
param(
    [string]$HelmPath = "helm",
    [string]$ChartPath = (Join-Path $PSScriptRoot "..\infra\helm\whartonto")
)

$ErrorActionPreference = "Stop"
$tempRoot = Join-Path ([System.IO.Path]::GetTempPath()) ("whartonto-helm-modes-" + [guid]::NewGuid().ToString("N"))
$qaOutput = Join-Path $tempRoot "qa.yaml"
$externalOutput = Join-Path $tempRoot "external.yaml"
$externalValues = Join-Path $tempRoot "values-external.yaml"

function Assert-Contains([string]$Text, [string]$Needle, [string]$Message) {
    if (-not $Text.Contains($Needle)) {
        throw "${Message}: missing '$Needle'"
    }
}

function Assert-NotContains([string]$Text, [string]$Needle, [string]$Message) {
    if ($Text.Contains($Needle)) {
        throw "${Message}: unexpected '$Needle'"
    }
}

function Render([string]$OutputPath, [string[]]$ValuesFiles, [string[]]$ExtraArguments = @()) {
    $arguments = @(
        "template", "mode-contract", $ChartPath,
        "--set-string", "dataSourceSecret.existingSecret=test-data-source-secret"
    )
    foreach ($valuesFile in $ValuesFiles) {
        $arguments += @("-f", $valuesFile)
    }
    $arguments += $ExtraArguments
    & $HelmPath @arguments | Set-Content -LiteralPath $OutputPath -Encoding utf8
    if ($LASTEXITCODE -ne 0) {
        throw "helm template failed for $OutputPath"
    }
    return Get-Content -Raw -LiteralPath $OutputPath
}

try {
    New-Item -ItemType Directory -Path $tempRoot -Force | Out-Null
    @'
postgresql:
  mode: external
  external:
    jdbcUrl: jdbc:postgresql://postgres.example.com:5432/whartonto
    existingSecret: prod-postgresql
    usernameKey: username
    passwordKey: password
redis:
  mode: external
  external:
    host: redis.example.com
    port: 6380
    existingSecret: prod-redis
    passwordKey: password
opensearch:
  enabled: true
  mode: external
  external:
    url: https://search.example.com
'@ | Set-Content -LiteralPath $externalValues -Encoding utf8

    $qaValues = Join-Path $ChartPath "values-dev.example.yaml"
    $qa = Render $qaOutput @($qaValues)
    Assert-Contains $qa "app.kubernetes.io/component: api" "QA must render API"
    Assert-Contains $qa "app.kubernetes.io/component: web" "QA must render Web"
    Assert-Contains $qa "app.kubernetes.io/component: postgresql" "QA must render PostgreSQL"
    Assert-Contains $qa "app.kubernetes.io/component: redis" "QA must render Redis"
    Assert-NotContains $qa "app.kubernetes.io/component: opensearch" "QA must not render disabled OpenSearch"

    $external = Render $externalOutput @($externalValues)
    Assert-Contains $external "jdbc:postgresql://postgres.example.com:5432/whartonto" "External PostgreSQL URL must reach API"
    Assert-Contains $external "redis.example.com" "External Redis host must reach API"
    Assert-Contains $external "https://search.example.com" "External OpenSearch URL must reach API"
    Assert-NotContains $external "app.kubernetes.io/component: postgresql" "External PostgreSQL must not render a StatefulSet"
    Assert-NotContains $external "app.kubernetes.io/component: redis" "External Redis must not render a Deployment"
    Assert-NotContains $external "app.kubernetes.io/component: opensearch" "External OpenSearch must not render a StatefulSet"
    Assert-NotContains $external "name: mode-contract-whartonto-secrets" "All-external dependencies must not render in-cluster secrets"

    $savedErrorActionPreference = $ErrorActionPreference
    $ErrorActionPreference = "Continue"
    try {
        $invalidOutput = & $HelmPath template invalid-mode $ChartPath `
            --set-string dataSourceSecret.existingSecret=test-data-source-secret `
            --set postgresql.mode=invalid 2>&1
        if ($LASTEXITCODE -eq 0 -or (-not ($invalidOutput -join "`n").Contains("postgresql.mode must be inCluster or external"))) {
            throw "Invalid dependency mode was not rejected by chart validation"
        }

        $invalidRedisOutput = & $HelmPath template invalid-redis-mode $ChartPath `
            --set-string dataSourceSecret.existingSecret=test-data-source-secret `
            --set redis.mode=invalid 2>&1
        if ($LASTEXITCODE -eq 0 -or (-not ($invalidRedisOutput -join "`n").Contains("redis.mode must be inCluster or external"))) {
            throw "Invalid redis mode was not rejected by chart validation"
        }

        $invalidOpenSearchOutput = & $HelmPath template invalid-opensearch-mode $ChartPath `
            --set-string dataSourceSecret.existingSecret=test-data-source-secret `
            --set opensearch.mode=invalid 2>&1
        if ($LASTEXITCODE -eq 0 -or (-not ($invalidOpenSearchOutput -join "`n").Contains("opensearch.mode must be inCluster or external"))) {
            throw "Invalid opensearch mode was not rejected by chart validation"
        }
    }
    finally {
        $ErrorActionPreference = $savedErrorActionPreference
    }

    Write-Output "Helm deployment mode contract tests passed"
}
finally {
    if (Test-Path -LiteralPath $tempRoot) {
        Remove-Item -LiteralPath $tempRoot -Recurse -Force
    }
}
