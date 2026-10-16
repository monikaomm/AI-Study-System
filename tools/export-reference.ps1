# Export the Claude-authored reference diagrams to PNG + SVG.
# Source : docs/diagrams/<reference folder whose name contains "claude">
# Output : docs/diagrams/images/<same folder name>/
#
# NOTE: keep this file ASCII-only. Windows PowerShell 5.1 reads .ps1 as ANSI/GBK
# when there is no BOM, so hard-coded non-ASCII folder names get corrupted.
# That is why the folders are located by wildcard instead of by literal name.
$ErrorActionPreference = 'Continue'

$exe = 'C:\Program Files\draw.io\draw.io.exe'
if (-not (Test-Path $exe)) { throw "draw.io not found at $exe" }

$diagrams = Join-Path $PSScriptRoot '..\docs\diagrams'
$diagrams = (Resolve-Path $diagrams).Path

$srcDir = Get-ChildItem -Path $diagrams -Directory |
  Where-Object { $_.Name -like '_*' -and $_.Name -like '*claude*' } |
  Select-Object -First 1
if (-not $srcDir) { throw "reference folder not found under $diagrams" }

$outDir = Join-Path $diagrams ('images\' + $srcDir.Name)
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$files = @(Get-ChildItem (Join-Path $srcDir.FullName '*.drawio') | Sort-Object Name)
Write-Host ("Source : " + $srcDir.FullName)
Write-Host ("Output : " + $outDir)
Write-Host ("Files  : " + $files.Count)

$fail = 0
foreach ($f in $files) {
  $png = Join-Path $outDir ($f.BaseName + '.png')
  $svg = Join-Path $outDir ($f.BaseName + '.svg')

  & $exe --export --format png --scale 2 --border 10 --output $png $f.FullName 2>$null | Out-Null
  & $exe --export --format svg --border 10 --output $svg $f.FullName 2>$null | Out-Null

  $p = if (Test-Path $png) { (Get-Item $png).Length } else { 0 }
  $s = if (Test-Path $svg) { (Get-Item $svg).Length } else { 0 }
  if ($p -eq 0) { $fail++ }
  Write-Host ("  PNG {0,10:N0} B   SVG {1,9:N0} B   {2}" -f $p, $s, $f.Name)
}

if ($fail -gt 0) { Write-Host ("DONE with $fail failure(s)"); exit 1 }
Write-Host 'DONE'
