param([switch]$Replace)
$ErrorActionPreference = 'Stop'
$root = Split-Path -Parent $PSScriptRoot
Push-Location $root
try {
    if (-not (Test-Path -LiteralPath '.git')) { throw 'Open the Kaporvia repository.' }
    git check-ignore -q -- secrets.properties
    if ($LASTEXITCODE -ne 0) { throw 'secrets.properties must be ignored and untracked.' }
    if ((Test-Path -LiteralPath 'secrets.properties') -and -not $Replace) {
        throw 'Configuration already exists. Use -Replace only if you need to change it.'
    }
    $url = (Read-Host 'Supabase project URL (https://...supabase.co)').Trim().TrimEnd('/')
    if ($url -cnotmatch '^https://[a-z0-9]+\.supabase\.co$') { throw 'Invalid project URL.' }
    $secure = Read-Host 'Supabase publishable key (sb_publishable_...)' -AsSecureString
    $key = [System.Net.NetworkCredential]::new('', $secure).Password.Trim()
    if ($key -cnotmatch '^sb_publishable_[A-Za-z0-9_-]+$') { throw 'Use a publishable key only.' }
    $path = Join-Path $root 'secrets.properties'
    [IO.File]::WriteAllText($path, "SUPABASE_URL=$url`nSUPABASE_PUBLISHABLE_KEY=$key`n", [Text.UTF8Encoding]::new($false))
    Write-Host 'Local client configuration saved. It is excluded from Git.' -ForegroundColor Green
} finally {
    Remove-Variable key,secure -ErrorAction SilentlyContinue
    Pop-Location
}
