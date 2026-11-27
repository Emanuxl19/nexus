# Runs every check bound to the Maven build and returns Maven's exit code unchanged.
# Requires JAVA_HOME pointing at a JDK 21+ (the Enforcer rule rejects older JDKs).
$ErrorActionPreference = 'Stop'
Push-Location (Join-Path $PSScriptRoot '..')
try {
    # Windows PowerShell 5.1 turns any stderr line of a native command into a terminating error under 'Stop'
    # when the caller redirects output. Maven's exit code is the only verdict here.
    $ErrorActionPreference = 'Continue'
    & .\mvnw.cmd -B -ntp clean verify
    $code = $LASTEXITCODE
} finally {
    Pop-Location
}
exit $code
