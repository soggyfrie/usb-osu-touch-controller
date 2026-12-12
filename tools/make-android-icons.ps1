param([Parameter(Mandatory=$true)][string]$ResDir)
# Generates launcher icons from the same D/F artwork as the Windows app icon.
# Outputs legacy mipmaps (all densities) and adaptive-icon foregrounds.
Add-Type -AssemblyName System.Drawing

function New-IconBitmap($size, $scale, $transparent) {
    $bmp = New-Object System.Drawing.Bitmap($size, $size)
    $g = [System.Drawing.Graphics]::FromImage($bmp)
    $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
    $g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAlias
    if (-not $transparent) {
        $bg = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 16, 18, 22))
        $g.FillRectangle($bg, 0, 0, $size, $size)
        $bg.Dispose()
    }
    # Artwork designed on a 256 canvas, scaled into the bitmap.
    $s = $size / 256.0
    # Padding used for adaptive foregrounds (artwork into centre safe zone).
    $pad = if ($transparent) { $size * 0.20 } else { 0 }
    $avail = $size - 2 * $pad
    $s = $avail / 256.0
    function Pt($x) { return $pad + $x * $s }
    $pink = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 255, 102, 170))
    $cyan = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 102, 204, 255))
    $r = 54 * $s
    $g.FillEllipse($pink, (Pt 80) - $r, (Pt 128) - $r, 2 * $r, 2 * $r)
    $g.FillEllipse($cyan, (Pt 176) - $r, (Pt 128) - $r, 2 * $r, 2 * $r)
    $font = New-Object System.Drawing.Font("Arial", (72 * $s), [System.Drawing.FontStyle]::Bold)
    $white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::White)
    $fmt = New-Object System.Drawing.StringFormat
    $fmt.Alignment = [System.Drawing.StringAlignment]::Center
    $fmt.LineAlignment = [System.Drawing.StringAlignment]::Center
    $g.DrawString("D", $font, $white, (New-Object System.Drawing.RectangleF((Pt 26), (Pt 74), (108 * $s), (108 * $s))), $fmt)
    $g.DrawString("F", $font, $white, (New-Object System.Drawing.RectangleF((Pt 122), (Pt 74), (108 * $s), (108 * $s))), $fmt)
    $g.Dispose(); $pink.Dispose(); $cyan.Dispose(); $font.Dispose(); $white.Dispose(); $fmt.Dispose()
    return $bmp
}

$densities = @(
    @{ name = "mdpi";    size = 48 },
    @{ name = "hdpi";    size = 72 },
    @{ name = "xhdpi";   size = 96 },
    @{ name = "xxhdpi";  size = 144 },
    @{ name = "xxxhdpi"; size = 192 }
)
foreach ($d in $densities) {
    $dir = Join-Path $ResDir ("mipmap-" + $d.name)
    New-Item -ItemType Directory -Force $dir | Out-Null
    foreach ($base in @("ic_launcher", "ic_launcher_round")) {
        $bmp = New-IconBitmap $d.size 1.0 $false
        $bmp.Save((Join-Path $dir "$base.png"), [System.Drawing.Imaging.ImageFormat]::Png)
        $bmp.Dispose()
    }
    Write-Host "legacy $($d.name) $($d.size)px"
}
# Adaptive foreground: 108dp canvas -> xxxhdpi = 432px, transparent, padded artwork.
$fgDir = Join-Path $ResDir "mipmap-xxxhdpi"
$bmp = New-IconBitmap 432 1.0 $true
$bmp.Save((Join-Path $fgDir "ic_launcher_foreground.png"), [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose()
Write-Host "adaptive foreground 432px"
