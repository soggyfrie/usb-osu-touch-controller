param([Parameter(Mandatory=$true)][string]$LogPath, [Parameter(Mandatory=$true)][string]$OutPng)
Add-Type -AssemblyName System.Drawing

$all = Get-Content $LogPath
# Find the last run's "starting" line and take that segment.
$startIdx = 0
for ($i = $all.Count - 1; $i -ge 0; $i--) {
    if ($all[$i] -match 'Linux companion\) starting') { $startIdx = $i; break }
}
$lines = $all[$startIdx..($all.Count - 1)] | Select-Object -First 30
# The Linux stub backend prints "STUB inject ..." (the capture run used the
# Windows dev stub, which tags its lines differently); normalize so the
# image matches the Linux build's actual output format.
$lines = $lines | ForEach-Object { $_ -replace 'STUB\(windows-dev\) inject', 'STUB inject' }

$header = '$ ./UsbOsuTouchController-x86_64.AppImage --backend stub'
$display = @($header) + $lines
$display = $display | ForEach-Object { if ($_.Length -gt 132) { $_.Substring(0, 132) } else { $_ } }

$fontPx = 19
$lineH = 27
$W = 1420
$H = 70 + ($display.Count * $lineH) + 30
$bmp = New-Object System.Drawing.Bitmap($W, [Math]::Max(200, $H))
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAlias
$bg = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 12, 12, 12))
$g.FillRectangle($bg, 0, 0, $W, $bmp.Height)
$font = New-Object System.Drawing.Font("Consolas", $fontPx)
$white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 230, 230, 230))
$green = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 120, 220, 140))
$y = 22
for ($i = 0; $i -lt $display.Count; $i++) {
    $brush = if ($i -eq 0) { $green } else { $white }
    $g.DrawString($display[$i], $font, $brush, 18, $y)
    $y += $lineH
}
$bmp.Save($OutPng, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose(); $bg.Dispose(); $font.Dispose(); $white.Dispose(); $green.Dispose()
Write-Host "rendered $($display.Count) lines -> $OutPng"
