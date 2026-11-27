# Fuzzes one target of HostileInputFuzzTest with Jazzer for the duration set in its @FuzzTest annotation.
# Usage: .\scripts\fuzz.ps1 classBytes   or   .\scripts\fuzz.ps1 archiveBytes
# A finding is written as crash-<hash> next to the seeds in src/test/resources and fails the run.
param([Parameter(Mandatory = $true)][ValidateSet('classBytes', 'archiveBytes')][string]$Target)
$ErrorActionPreference = 'Continue'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    $env:JAZZER_FUZZ = '1'
    & .\mvnw.cmd -B -ntp test "-Dtest=HostileInputFuzzTest#$Target" "-Djacoco.skip=true"
    $code = $LASTEXITCODE
} finally {
    Remove-Item Env:JAZZER_FUZZ -ErrorAction SilentlyContinue
    Pop-Location
}
exit $code
