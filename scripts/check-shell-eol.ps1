$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path -Parent $PSScriptRoot
$rawEntries = @(& git -C $repoRoot ls-files --eol -- '*.sh' '*.bash')
if ($LASTEXITCODE -ne 0) {
    throw 'Unable to inspect shell file line endings'
}
$entries = @(
    $rawEntries | Where-Object {
        $parts = $_ -split "`t", 2
        $parts.Count -eq 2 -and (Test-Path -LiteralPath (Join-Path $repoRoot $parts[1]))
    }
)

$invalid = @($entries | Where-Object { $_ -notmatch '^i/lf\s+w/lf\s+' })
if ($invalid.Count -gt 0) {
    $invalid | ForEach-Object { Write-Error "Shell file must use LF: $_" }
    exit 1
}

Write-Output "Shell EOL check passed ($($entries.Count) files)"
