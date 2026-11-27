# Fuzzes one target of HostileInputFuzzTest with Jazzer.
# Usage: .\scripts\fuzz.ps1 <classBytes|archiveBytes|archiveStream> [duration]
# The duration defaults to the 60s of the @FuzzTest annotation; pass e.g. 10m for a long round.
# A finding is written as crash-<hash> next to the seeds in src/test/resources and fails the run.
param(
    [Parameter(Mandatory = $true)][ValidateSet('classBytes', 'archiveBytes', 'archiveStream')][string]$Target,
    [ValidatePattern('^\d+[smh]$')][string]$Duration = '60s'
)
$ErrorActionPreference = 'Continue'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $env:JAZZER_FUZZ = '1'
    & .\mvnw.cmd -B -ntp test "-Dtest=HostileInputFuzzTest#$Target" "-Djacoco.skip=true" "-Djazzer.max_duration=$Duration"
    $code = $LASTEXITCODE
} finally {
    Remove-Item Env:JAZZER_FUZZ -ErrorAction SilentlyContinue
    Pop-Location
}
exit $code
