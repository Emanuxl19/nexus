[CmdletBinding()]
param([switch]$IncludeOptional)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
$dest = Join-Path $root '.vendor/refs'
if (-not (Get-Command git -ErrorAction SilentlyContinue)) { throw 'Git nao encontrado.' }
New-Item -ItemType Directory -Force -Path $dest | Out-Null
$repos = [ordered]@{
    'superpowers' = 'https://github.com/obra/superpowers.git'
    'claude-code-java' = 'https://github.com/decebals/claude-code-java.git'
    'anthropic-skills' = 'https://github.com/anthropics/skills.git'
}
if ($IncludeOptional) {
    $repos['leanrea'] = 'https://github.com/aicodeking/leanrea.git'
    $repos['universal-reverse-engineering'] = 'https://github.com/emiluzelac/universal-reverse-engineering.git'
    $repos['rea'] = 'https://github.com/morluto/rea.git'
}
$hooks = Join-Path $dest '.empty-hooks'
New-Item -ItemType Directory -Force -Path $hooks | Out-Null
$commits = @()
foreach ($entry in $repos.GetEnumerator()) {
    $path = Join-Path $dest $entry.Key
    if (Test-Path -LiteralPath $path) {
        Write-Warning "Ja existe: $path. Nao atualizado automaticamente."
        continue
    }
    & git -c "core.hooksPath=$hooks" -c submodule.recurse=false clone --depth 1 -- $entry.Value $path
    if ($LASTEXITCODE -ne 0) { throw "Falha clonando $($entry.Key)" }
    $sha = & git -C $path rev-parse HEAD
    if ($LASTEXITCODE -ne 0) { throw "Falha lendo commit de $($entry.Key)" }
    $commits += "$($entry.Key) $sha $($entry.Value)"
}
if ($commits.Count -gt 0) { $commits | Add-Content -Encoding UTF8 (Join-Path $dest 'COMMITS.txt') }
Write-Host 'Referencias clonadas. Revise antes de ativar Skills. Nenhum instalador executado.'
