# Copy the target .doc into a local writable work dir and dump its structure.
# ASCII-only script. Chinese text goes to a UTF-8 dump file read by the agent's tools.
$ErrorActionPreference = 'Stop'

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$work = Join-Path $root '_temp\report'
New-Item -ItemType Directory -Force -Path $work | Out-Null

# locate the desktop .docx/.doc by wildcard (avoid non-ASCII literals in this script)
$desk = 'C:\Users\TR\OneDrive\Desktop'
$src = Get-ChildItem $desk -File | Where-Object { $_.Name -like '*.doc*' -and $_.Name -like '*2*' } |
  Sort-Object Length -Descending | Select-Object -First 1
if (-not $src) { throw 'target .doc not found on Desktop' }
Write-Host ("source : " + $src.FullName + "  " + $src.Length + " B")

$local = Join-Path $work 'report.doc'
Copy-Item $src.FullName $local -Force
Write-Host ("copied : " + $local)

# dump paragraphs
Get-Process WINWORD -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep 1

$dump = Join-Path $work 'structure.txt'
$lines = New-Object System.Collections.Generic.List[string]
$word = New-Object -ComObject Word.Application
$word.Visible = $false
$word.DisplayAlerts = 0
try { $word.Options.SaveInterval = 0 } catch {}
$doc = $word.Documents.Open($local, $false, $true)
$lines.Add('Paragraphs=' + $doc.Paragraphs.Count + '  InlineShapes=' + $doc.InlineShapes.Count + '  Tables=' + $doc.Tables.Count + '  Pages=' + $doc.ComputeStatistics(2))
$i = 0
foreach ($p in $doc.Paragraphs) {
  $i++
  $t = $p.Range.Text -replace "[\r\a\t]", ' '
  $t = $t.Trim()
  $style = ''
  try { $style = $p.Style.NameLocal } catch {}
  if ($t.Length -gt 70) { $t = $t.Substring(0, 70) + '...' }
  $lines.Add(('[{0,3}] <{1}> {2}' -f $i, $style, $t))
}
$doc.Close(0)
$word.Quit()
[System.IO.File]::WriteAllLines($dump, $lines, (New-Object System.Text.UTF8Encoding($false)))
Write-Host ("dump written: " + $dump + "  (" + $lines.Count + " lines)")
