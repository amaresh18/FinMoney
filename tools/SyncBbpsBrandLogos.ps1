# Downloads 128px official favicons for domains listed in OfficialBrandLogoDirectory rules.
# Run from repo root when refreshing bundled HD marks for offline BBPS billers.
# Partner logos from Merchant247 APIs are preferred at runtime; this is a backup cache.

param(
    [string]$OutputDir = "app\src\main\res\drawable-xxhdpi",
    [int]$MaxDownloads = 120
)

$ErrorActionPreference = "Stop"
$rulesFile = Join-Path $PSScriptRoot "..\app\src\main\java\com\example\ui\screens\merchant247\OfficialBrandLogoDirectory.kt"
if (-not (Test-Path $rulesFile)) { throw "Rules file not found: $rulesFile" }

$text = Get-Content $rulesFile -Raw
$domains = [regex]::Matches($text, '},\s*"([a-z0-9][a-z0-9.-]+\.[a-z]{2,})"') |
    ForEach-Object { $_.Groups[1].Value } |
    Select-Object -Unique

New-Item -ItemType Directory -Force -Path $OutputDir | Out-Null
$count = 0
foreach ($domain in $domains) {
    if ($count -ge $MaxDownloads) { break }
    $safe = ($domain -replace '[^a-z0-9]+', '_').Trim('_')
    $out = Join-Path $OutputDir "brand_net_$safe.png"
    if (Test-Path $out) { continue }
    $url = "https://www.google.com/s2/favicons?domain=$domain&sz=128"
    try {
        Invoke-WebRequest -Uri $url -OutFile $out -UseBasicParsing
        $count++
        Write-Host "Saved $domain -> $out"
    } catch {
        Write-Warning "Skip $domain : $_"
    }
}
Write-Host "Done. Downloaded $count icons. Wire drawable aliases in OriginalBrandLogo.kt as needed."