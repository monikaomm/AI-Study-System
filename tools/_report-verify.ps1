# Verify the filled report: list inline shape sizes, check they fit the text area, export a PDF preview.
# ASCII-only script.
$ErrorActionPreference = 'Stop'

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$work = Join-Path $root '_temp\report'
$target = Join-Path $work 'filled.doc'
$pdf = Join-Path $work 'preview.pdf'
$report = Join-Path $work 'shapes.txt'
$utf8 = New-Object System.Text.UTF8Encoding($false)
if (-not (Test-Path $target)) { throw "missing: $target" }

Get-Process WINWORD -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep 2

$word = New-Object -ComObject Word.Application
$word.Visible = $false
$word.DisplayAlerts = 0
try { $word.Options.SaveInterval = 0 } catch {}
$doc = $word.Documents.Open($target, $false, $true)

$ps = $doc.PageSetup
$textW = $ps.PageWidth - $ps.LeftMargin - $ps.RightMargin
$textH = $ps.PageHeight - $ps.TopMargin - $ps.BottomMargin

$out = New-Object System.Collections.Generic.List[string]
$out.Add("text area = " + [math]::Round($textW,1) + " x " + [math]::Round($textH,1) + " pt")
$out.Add("pages = " + $doc.ComputeStatistics(2) + "   inline shapes = " + $doc.InlineShapes.Count)
$i = 0
foreach ($s in $doc.InlineShapes) {
  $i++
  $w = [math]::Round($s.Width, 1)
  $h = [math]::Round($s.Height, 1)
  $fitW = if ($w -le $textW + 1) { 'OK ' } else { 'OVER' }
  $fitH = if ($h -le $textH + 1) { 'OK ' } else { 'OVER' }
  $out.Add(("shape[{0}] w={1,6} h={2,6}  width:{3} height:{4}  type={5}" -f $i, $w, $h, $fitW, $fitH, $s.Type))
}
$out.Add("total shapes = " + $doc.InlineShapes.Count)
[System.IO.File]::WriteAllLines($report, $out, $utf8)

if (Test-Path $pdf) { Remove-Item $pdf -Force }
$doc.ExportAsFixedFormat($pdf, 17)
$out.Add("pdf = " + (Get-Item $pdf).Length + " B")
[System.IO.File]::WriteAllLines($report, $out, $utf8)

$doc.Close(0)
$word.Quit()
Write-Host ("shapes report: " + $report)
Get-Content $report | ForEach-Object { Write-Host $_ }
Write-Host 'VERIFY DONE'
