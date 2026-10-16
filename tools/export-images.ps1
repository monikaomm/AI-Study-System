# Export docs/diagrams/*.drawio to PNG + SVG using the draw.io desktop CLI.
# Output goes to docs/diagrams/exports/
# NOTE: keep this file ASCII-only. Windows PowerShell 5.1 reads .ps1 as ANSI/GBK
# when there is no BOM, which corrupts any non-ASCII characters.
# Usage: powershell -ExecutionPolicy Bypass -File tools\export-images.ps1
$ErrorActionPreference = 'Continue'

$exe = 'C:\Program Files\draw.io\draw.io.exe'
if (-not (Test-Path $exe)) { throw "draw.io not found at $exe" }

$dir = Join-Path $PSScriptRoot '..\docs\diagrams'
$out = Join-Path $dir 'exports'
New-Item -ItemType Directory -Force -Path $out | Out-Null

$files = @(Get-ChildItem (Join-Path $dir '*.drawio') | Sort-Object Name)
Write-Host ("Exporting " + $files.Count + " diagrams to " + $out)

$fail = 0
foreach ($f in $files) {
  $png = Join-Path $out ($f.BaseName + '.png')
  $svg = Join-Path $out ($f.BaseName + '.svg')

  # PNG: 2x scale for crisp printing, 10px white border.
  & $exe --export --format png --scale 2 --border 10 --output $png $f.FullName 2>$null | Out-Null
  # SVG: vector, stays sharp when scaled in Word / Markdown.
  & $exe --export --format svg --border 10 --output $svg $f.FullName 2>$null | Out-Null

  $p = if (Test-Path $png) { (Get-Item $png).Length } else { 0 }
  $s = if (Test-Path $svg) { (Get-Item $svg).Length } else { 0 }
  if ($p -eq 0) { $fail++ }
  Write-Host ("  PNG {0,10:N0} B   SVG {1,9:N0} B   {2}" -f $p, $s, $f.Name)
}

if ($fail -gt 0) {
  Write-Host ("DONE with $fail failure(s)")
  exit 1
}
Write-Host 'DONE'
