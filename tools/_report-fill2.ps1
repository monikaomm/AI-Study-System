# Fill the report body and save IN PLACE (native .doc save, no format conversion).
# The previous attempt hung for >15 min inside SaveAs2(.docx) — in-place Save is the fast path.
# ASCII-only script: all Chinese text comes from UTF-8 files.
#
# Usage: powershell -ExecutionPolicy Bypass -File tools\_report-fill2.ps1
$ErrorActionPreference = 'Stop'

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$work = Join-Path $root '_temp\report'
$src = Join-Path $work 'report.doc'
$target = Join-Path $work 'filled.doc'
$contentPath = Join-Path $work 'content.txt'
$anchorPath = Join-Path $work 'anchor.txt'
$dumpPath = Join-Path $work 'structure-after.txt'
$utf8 = New-Object System.Text.UTF8Encoding($false)

foreach ($f in @($src, $contentPath, $anchorPath)) { if (-not (Test-Path $f)) { throw "missing: $f" } }
Get-ChildItem $work -Filter '~$*' -Force -ErrorAction SilentlyContinue | Remove-Item -Force -ErrorAction SilentlyContinue

$lines = [System.IO.File]::ReadAllLines($contentPath, $utf8)
$anchors = [System.IO.File]::ReadAllLines($anchorPath, $utf8)
$startAnchor = $anchors[0].Trim()
$endAnchor = $anchors[1].Trim()

Get-Process WINWORD -ErrorAction SilentlyContinue | Stop-Process -Force
Start-Sleep 2

$word = New-Object -ComObject Word.Application
$word.Visible = $false
$word.DisplayAlerts = 0
try { $word.Options.SaveInterval = 0 } catch {}
try { $word.Options.WarnBeforeSavingPrintingSendingMarkup = $false } catch {}
try { $word.Options.CheckGrammarAsYouType = $false } catch {}
try { $word.Options.CheckSpellingAsYouType = $false } catch {}

$doc = $word.Documents.Open($src, $false, $false)
$doc.TrackRevisions = $false
Write-Host ("opened: paragraphs=" + $doc.Paragraphs.Count + " shapes=" + $doc.InlineShapes.Count)

$startPara = $null; $endPara = $null; $idx = 0
foreach ($p in $doc.Paragraphs) {
  $idx++
  $t = $p.Range.Text
  if (-not $startPara -and $t.Contains($startAnchor)) { $startPara = $p; continue }
  if ($startPara -and $t.Contains($endAnchor)) { $endPara = $p; break }
}
if (-not $startPara) { throw 'start anchor not found' }
if (-not $endPara) { throw 'end anchor not found' }

$delFrom = $startPara.Range.End
$delTo = $endPara.Range.Start
if ($delTo -gt $delFrom) { $doc.Range($delFrom, $delTo).Delete() | Out-Null }
Write-Host ("deleted chars=" + ($delTo - $delFrom) + "  shapes now=" + $doc.InlineShapes.Count)

$ps = $doc.PageSetup
$textW = $ps.PageWidth - $ps.LeftMargin - $ps.RightMargin
$textH = $ps.PageHeight - $ps.TopMargin - $ps.BottomMargin
$maxH = $textH * 0.80

$pos = $delFrom
$added = 0
$imgs = 0

function Add-Para {
  param([int]$at, [string]$text, [double]$size, [bool]$bold, [int]$align, [bool]$keep = $false)
  $rng = $doc.Range($at, $at)
  $rng.InsertAfter($text + "`r")
  $ins = $doc.Range($at, $at + $text.Length)
  if ($size -gt 0) { $ins.Font.Size = $size }
  if ($bold) { $ins.Font.Bold = -1 }
  if ($align -ge 0) { $ins.ParagraphFormat.Alignment = $align }
  if ($keep) { $ins.ParagraphFormat.KeepWithNext = -1 }
  return ($at + $text.Length + 1)
}

foreach ($line in $lines) {
  if ($line.Trim().Length -eq 0) { continue }
  $bar = $line.IndexOf('|')
  if ($bar -lt 1) { continue }
  $marker = $line.Substring(0, $bar)
  $text = $line.Substring($bar + 1)
  switch ($marker) {
    'H1'  { $pos = Add-Para $pos $text 12 $true -1 $true; $added++ }
    'H2'  { $pos = Add-Para $pos $text 11 $true -1 $true; $added++ }
    'P'   { $pos = Add-Para $pos $text 0 $false -1; $added++ }
    'CAP' { $pos = Add-Para $pos $text 9 $false 1; $added++ }
    'IMG' {
      if (-not (Test-Path $text)) { throw ("image not found: " + $text) }
      $rng = $doc.Range($pos, $pos)
      $shp = $doc.InlineShapes.AddPicture($text, 0, -1, $rng)
      $shp.LockAspectRatio = -1
      $shp.Width = $textW
      if ($shp.Height -gt $maxH) { $shp.Width = $textW * ($maxH / $shp.Height) }
      # 图片与紧随其后的图注保持在同一页
      $shp.Range.ParagraphFormat.KeepWithNext = -1
      $pos = $shp.Range.End
      $r = $doc.Range($pos, $pos); $r.InsertAfter("`r"); $pos = $r.End
      $imgs++
    }
    default { Write-Host ("  ? unknown marker " + $marker) }
  }
}
Write-Host ("inserted paragraphs=" + $added + " images=" + $imgs)

# ---- in-place save (native format) ----
$sw = [System.Diagnostics.Stopwatch]::StartNew()
$doc.Save()
$sw.Stop()
Write-Host ("saved in place in " + [math]::Round($sw.Elapsed.TotalSeconds, 1) + " s")

# copy the saved file out, then close
Copy-Item $src $target -Force
Write-Host ("copied to: " + $target + "  " + (Get-Item $target).Length + " B")
$doc.Close(0)
$word.Quit()
Start-Sleep 2

# ---- verify ----
$word2 = New-Object -ComObject Word.Application
$word2.Visible = $false
$word2.DisplayAlerts = 0
$v = $word2.Documents.Open($target, $false, $true)
$out = New-Object System.Collections.Generic.List[string]
$out.Add('Paragraphs=' + $v.Paragraphs.Count + '  InlineShapes=' + $v.InlineShapes.Count + '  Pages=' + $v.ComputeStatistics(2))
$i = 0
foreach ($p in $v.Paragraphs) {
  $i++
  $t = ($p.Range.Text -replace "[\r\a\t]", ' ').Trim()
  if ($t.Length -gt 58) { $t = $t.Substring(0, 58) + '...' }
  $out.Add(('[{0,3}] {1}' -f $i, $t))
}
$v.Close(0)
$word2.Quit()
[System.IO.File]::WriteAllLines($dumpPath, $out, $utf8)
Write-Host ("verify dump: " + $dumpPath + " (" + $out.Count + " lines)")
Write-Host 'FILL2 DONE'
