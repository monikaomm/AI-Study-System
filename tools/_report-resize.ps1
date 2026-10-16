# Downscale report figures to print-appropriate resolution before inserting them into Word.
# Why: the exported PNGs are ~5000x4000 px. Displayed at ~408 pt (=5.7 in) that is >850 DPI,
# which makes Word hang when exporting to PDF or converting formats.
# Target: 300 DPI at the displayed width  ->  px = pt / 72 * 300
# Sources are never upscaled. Output overwrites _temp\report\img\figN.*
# ASCII-only script. Usage: powershell -ExecutionPolicy Bypass -File tools\_report-resize.ps1
$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$dir = Join-Path $root '_temp\report\img'

# displayed width in points, taken from the shape report
$targets = @(
  @{ file = 'fig1.png'; pt = 408.5 },
  @{ file = 'fig2.png'; pt = 409.0 },
  @{ file = 'fig3.png'; pt = 409.0 },
  @{ file = 'fig4.png'; pt = 409.0 },
  @{ file = 'fig5.jpg'; pt = 408.0 },
  @{ file = 'fig6.jpg'; pt = 365.0 },
  @{ file = 'fig7.jpg'; pt = 408.0 }
)

$enc = [System.Drawing.Imaging.Encoder]::Quality
foreach ($t in $targets) {
  $path = Join-Path $dir $t.file
  if (-not (Test-Path $path)) { Write-Host ("  ! missing " + $t.file); continue }
  $before = (Get-Item $path).Length
  $img = [System.Drawing.Image]::FromFile($path)
  $maxW = [int][math]::Round($t.pt / 72.0 * 300.0)
  Write-Host ($t.file + "  " + $img.Width + "x" + $img.Height + "  target max width " + $maxW)
  if ($img.Width -le $maxW) {
    Write-Host ("     already within target, kept as is")
    $img.Dispose()
    continue
  }
  $ratio = $maxW / [double]$img.Width
  $nw = [int][math]::Round($img.Width * $ratio)
  $nh = [int][math]::Round($img.Height * $ratio)
  $bmp = New-Object System.Drawing.Bitmap($nw, $nh)
  $g = [System.Drawing.Graphics]::FromImage($bmp)
  $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
  $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
  $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
  $g.DrawImage($img, 0, 0, $nw, $nh)
  $g.Dispose()
  $img.Dispose()

  $tmp = Join-Path $dir ('tmp_' + $t.file)
  if ([IO.Path]::GetExtension($t.file) -eq '.png') {
    $bmp.Save($tmp, [System.Drawing.Imaging.ImageFormat]::Png)
  } else {
    $ps = New-Object System.Drawing.Imaging.EncoderParameters(1)
    $ps.Param[0] = New-Object System.Drawing.Imaging.EncoderParameter($enc, [int64]88)
    $codec = [System.Drawing.Imaging.ImageCodecInfo]::GetImageEncoders() | Where-Object { $_.MimeType -eq 'image/jpeg' }
    $bmp.Save($tmp, $codec, $ps)
    $ps.Dispose()
  }
  $bmp.Dispose()
  Move-Item $tmp $path -Force
  $after = (Get-Item $path).Length
  Write-Host ("     -> " + $nw + "x" + $nh + "   " + [math]::Round($before/1KB) + " KB -> " + [math]::Round($after/1KB) + " KB")
}
Write-Host 'RESIZE DONE'
