# Secret scan (Gitleaks) and known-vulnerability scan of the Maven dependencies (OSV-Scanner).
# Both binaries are expected under .tools/, which is not versioned; see docs/QUALITY_GATE.md for how to obtain them.
# Exit code: 0 when both scans are clean, 1 when either reports a finding, 2 when a tool is missing (BLOCKED).
$ErrorActionPreference = 'Continue'
$root = Join-Path $PSScriptRoot '..'
$gitleaks = Join-Path $root '.tools\gitleaks\gitleaks.exe'
$osv = Join-Path $root '.tools\osv\osv-scanner_windows_amd64.exe'
if (-not (Test-Path $gitleaks) -or -not (Test-Path $osv)) {
    Write-Output 'BLOCKED: gitleaks or osv-scanner not found under .tools/'
    exit 2
}
Push-Location $root
try {
    & $gitleaks git --redact --no-banner --exit-code 1 .
    $secrets = $LASTEXITCODE
    & $osv scan source --lockfile pom.xml
    $vulnerabilities = $LASTEXITCODE
} finally {
    Pop-Location
}
if ($secrets -ne 0 -or $vulnerabilities -ne 0) {
    Write-Output "FAILED: gitleaks=$secrets osv-scanner=$vulnerabilities"
    exit 1
}
Write-Output 'PASSED: no secrets and no known vulnerabilities'
exit 0
