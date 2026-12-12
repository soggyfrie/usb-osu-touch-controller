param([Parameter(Mandatory=$true)][string]$OutPng)
Add-Type -AssemblyName System.Drawing
$W = 1280; $H = 640
$bmp = New-Object System.Drawing.Bitmap($W, $H)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAlias
$bg = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 16, 18, 22))
$g.FillRectangle($bg, 0, 0, $W, $H)

function Circle($cx, $cy, $r, $c) {
    $b = New-Object System.Drawing.SolidBrush($c)
    $g.FillEllipse($b, $cx - $r, $cy - $r, 2 * $r, 2 * $r); $b.Dispose()
}
Circle 210 320 130 ([System.Drawing.Color]::FromArgb(255,255,102,170))
Circle 375 320 130 ([System.Drawing.Color]::FromArgb(255,102,204,255))

$white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::White)
$gray = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255,190,195,205))
$fmt = New-Object System.Drawing.StringFormat
$fmt.Alignment = [System.Drawing.StringAlignment]::Center
$fmt.LineAlignment = [System.Drawing.StringAlignment]::Center
$fLetter = New-Object System.Drawing.Font("Arial", 150, [System.Drawing.FontStyle]::Bold)
$g.DrawString("D", $fLetter, $white, (New-Object System.Drawing.RectangleF(80, 190, 260, 260)), $fmt)
$g.DrawString("F", $fLetter, $white, (New-Object System.Drawing.RectangleF(245, 190, 260, 260)), $fmt)

$left = New-Object System.Drawing.StringFormat
$left.Alignment = [System.Drawing.StringAlignment]::Near
$left.LineAlignment = [System.Drawing.StringAlignment]::Center
$fTitle = New-Object System.Drawing.Font("Arial", 54, [System.Drawing.FontStyle]::Bold)
$fSub = New-Object System.Drawing.Font("Arial", 28, [System.Drawing.FontStyle]::Regular)
$fSub2 = New-Object System.Drawing.Font("Arial", 26, [System.Drawing.FontStyle]::Regular)
$g.DrawString("USB osu! Touch", $fTitle, $white, (New-Object System.Drawing.RectangleF(580, 140, 660, 100)), $left)
$g.DrawString("Controller", $fTitle, $white, (New-Object System.Drawing.RectangleF(580, 240, 660, 100)), $left)
$g.DrawString("Phone -> USB -> D/F keys", $fSub, $gray, (New-Object System.Drawing.RectangleF(584, 380, 660, 70)), $left)
$g.DrawString("Windows - Linux - MIT", $fSub2, $gray, (New-Object System.Drawing.RectangleF(584, 440, 660, 60)), $left)

$bmp.Save($OutPng, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose(); $bg.Dispose(); $white.Dispose(); $gray.Dispose(); $fmt.Dispose(); $left.Dispose(); $fLetter.Dispose(); $fTitle.Dispose(); $fSub.Dispose(); $fSub2.Dispose()
Write-Host "social preview: $OutPng"
