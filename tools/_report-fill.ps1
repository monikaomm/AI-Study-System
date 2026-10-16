# Fill the "report body" section of the local .doc copy with the experiment-2 content
# and insert 7 figures. ASCII-only script: all Chinese text comes from UTF-8 files.
#
#   content.txt : marker|text  (H1 / H2 / P / IMG / CAP)
#   anchor.txt  : line1 = start anchor, line2 = end anchor
#
# Usage: powershell -ExecutionPolicy Bypass -File tools\_report-fill.ps1
$ErrorActionPreference = 'Stop'

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$work = Join-Path $root '_temp\report'
$src = Join-Path $work 'report.doc'
if (-not (Test-Path $src)) { throw "work copy not found: $src" }

$contentPath = Join-Path $work 'content.txt'
$anchorPath = Join-Path $work 'anchor.txt'
$outDocx = Join-Path $work 'filled.docx'
$outDoc = Join-Path $work 'filled.doc'
$dumpPath = Join-Path $work 'structure-after.txt'
foreach ($f in @($contentPath, $anchorPath)) { if (-not (Test-Path $f)) { throw "missing input: $f" } }

$utf8 = New-Object System.Text.UTF8Encoding($false)
$lines = [System.IO.File]::ReadAllLines($contentPath, $utf8)
$anchors = [System.IO.File]::ReadAllLines($anchorPath, $utf8)
$startAnchor = $anchors[0].Trim()
$endAnchor = $anchors[1].Trim()
Write-Host ("start anchor: [" + $startAnchor + "]  end anchor: [" + $endAnchor + "]")
Write-Host ("content lines: " + $lines.Count)

Get-Process WINWORD -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep 2

$word = New-Object -ComObject Word.Application
$word.Visible = $false
$word.DisplayAlerts = 0
try { $word.Options.SaveInterval = 0 } catch {}
try { $word.Options.WarnBeforeSavingPrintingSendingMarkup = $false } catch {}

$doc = $word.Documents.Open($src, $false, $false)
Write-Host ("opened: paragraphs=" + $doc.Paragraphs.Count + " shapes=" + $doc.InlineShapes.Count)

# ---------- 1. locate anchors ----------
$startPara = $null
$endPara = $null
$idx = 0
foreach ($p in $doc.Paragraphs) {
  $idx++
  $t = $p.Range.Text
  if (-not $startPara -and $t.Contains($startAnchor)) { $startPara = $p; $startNo = $idx; continue }
  if ($startPara -and $t.Contains($endAnchor)) { $endPara = $p; $endNo = $idx; break }
}
if (-not $startPara) { throw 'start anchor not found' }
if (-not $endPara) { throw 'end anchor not found' }
Write-Host ("anchors found at paragraph " + $startNo + " and " + $endNo)

# ---------- 2. delete old body (keeps both anchor paragraphs) ----------
$delFrom = $startPara.Range.End
$delTo = $endPara.Range.Start
if ($delTo -gt $delFrom) {
  $doc.Range($delFrom, $delTo).Delete() | Out-Null
  Write-Host ("deleted " + ($delTo - $delFrom) + " characters of old content")
}
Write-Host ("shapes after delete = " + $doc.InlineShapes.Count)

# ---------- 3. geometry for images ----------
$ps = $doc.PageSetup
$textW = $ps.PageWidth - $ps.LeftMargin - $ps.RightMargin
$textH = $ps.PageHeight - $ps.TopMargin - $ps.BottomMargin
$maxH = $textH * 0.80
Write-Host ("text area: " + [math]::Round($textW, 1) + " x " + [math]::Round($textH, 1) + " pt")

# ---------- 4. insert content ----------
$pos = $delFrom
$added = 0
$imgCount = 0

function Add-Para {
  param([int]$at, [string]$text, [double]$size, [bool]$bold, [int]$align)
  $rng = $doc.Range($at, $at)
  $rng.InsertAfter($text + "`r")
  $ins = $doc.Range($at, $at + $text.Length)
  if ($size -gt 0) { $ins.Font.Size = $size }
  if ($bold) { $ins.Font.Bold = -1 }
  if ($align -ge 0) { $ins.ParagraphFormat.Alignment = $align }
  return ($at + $text.Length + 1)
}

foreach ($line in $lines) {
  if ($line.Trim().Length -eq 0) { continue }
  $bar = $line.IndexOf('|')
  if ($bar -lt 1) { continue }
  $marker = $line.Substring(0, $bar)
  $text = $line.Substring($bar + 1)
  switch ($marker) {
    'H1' { $pos = Add-Para $pos $text 12 $true -1; $added++ }
    'H2' { $pos = Add-Para $pos $text 11 $true -1; $added++ }
    'P'  { $pos = Add-Para $pos $text 0 $false -1; $added++ }
    'CAP' { $pos = Add-Para $pos $text 9 $false 1; $added++ }
    'IMG' {
      $rng = $doc.Range($pos, $pos)
      if (-not (Test-Path $text)) { throw ("image not found: " + $text) }
      $shp = $doc.InlineShapes.AddPicture($text, 0, -1, $rng)
      $shp.LockAspectRatio = -1
      $shp.Width = $textW
      if ($shp.Height -gt $maxH) { $shp.Width = $textW * ($maxH / $shp.Height) }
      $pos = $shp.Range.End
      $r = $doc.Range($pos, $pos)
      $r.InsertAfter("`r")
      $pos = $r.End
      $imgCount++
    }
    default { Write-Host ("  ? unknown marker: " + $marker) }
  }
}
Write-Host ("inserted paragraphs=" + $added + " images=" + $imgCount)

# ---------- 5. save ----------
if (Test-Path $outDocx) { Remove-Item $outDocx -Force }
if (Test-Path $outDoc) { Remove-Item $outDoc -Force }
$doc.SaveAs2($outDocx, 16)
Write-Host ("saved docx: " + (Get-Item $outDocx).Length + " B")
$doc.SaveAs2($outDoc, 0)
Write-Host ("saved doc : " + (Get-Item $outDoc).Length + " B")
$doc.Close(0)
$word.Quit()
Start-Sleep 2

# ---------- 6. verify ----------
$word2 = New-Object -ComObject Word.Application
$word2.Visible = $false
$word2.DisplayAlerts = 0
$v = $word2.Documents.Open($outDocx, $false, $true)
$lines2 = New-Object System.Collections.Generic.List[string]
$lines2.Add('Paragraphs=' + $v.Paragraphs.Count + '  InlineShapes=' + $v.InlineShapes.Count + '  Pages=' + $v.ComputeStatistics(2))
$i = 0
foreach ($p in $v.Paragraphs) {
  $i++
  $t = ($p.Range.Text -replace "[\r\a\t]", ' ').Trim()
  if ($t.Length -gt 60) { $t = $t.Substring(0, 60) + '...' }
  $lines2.Add(('[{0,3}] {1}' -f $i, $t))
}
$v.Close(0)
$word2.Quit()
[System.IO.File]::WriteAllLines($dumpPath, $lines2, $utf8)
Write-Host ("verify dump: " + $dumpPath + "  (" + $lines2.Count + " lines)")
Write-Host 'FILL DONE'
