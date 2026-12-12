param([Parameter(Mandatory=$true)][string]$OutIco)
Add-Type -AssemblyName System.Drawing

$size = 256
$bmp = New-Object System.Drawing.Bitmap($size, $size)
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::AntiAlias
$g.TextRenderingHint = [System.Drawing.Text.TextRenderingHint]::AntiAlias

$bg = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::FromArgb(255, 16, 18, 22))
$g.FillRectangle($bg, 0, 0, $size, $size)

function Draw-Circle($cx, $cy, $r, $argb) {
    $c = [System.Drawing.Color]::FromArgb($argb)
    $b = New-Object System.Drawing.SolidBrush($c)
    $g.FillEllipse($b, $cx - $r, $cy - $r, 2 * $r, 2 * $r)
    $b.Dispose()
}
Draw-Circle 80 128 54 ([System.Drawing.Color]::FromArgb(255,255,102,170).ToArgb())
Draw-Circle 176 128 54 ([System.Drawing.Color]::FromArgb(255,102,204,255).ToArgb())

$font = New-Object System.Drawing.Font("Arial", 72, [System.Drawing.FontStyle]::Bold)
$white = New-Object System.Drawing.SolidBrush([System.Drawing.Color]::White)
$fmt = New-Object System.Drawing.StringFormat
$fmt.Alignment = [System.Drawing.StringAlignment]::Center
$fmt.LineAlignment = [System.Drawing.StringAlignment]::Center
$g.DrawString("D", $font, $white, (New-Object System.Drawing.RectangleF(26, 74, 108, 108)), $fmt)
$g.DrawString("F", $font, $white, (New-Object System.Drawing.RectangleF(122, 74, 108, 108)), $fmt)

$pngPath = [System.IO.Path]::ChangeExtension($OutIco, ".png")
$bmp.Save($pngPath, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose(); $font.Dispose(); $white.Dispose(); $bg.Dispose(); $fmt.Dispose()

# Wrap PNG in ICO container (Vista+ style: PNG-compressed 256x256 entry)
$png = [System.IO.File]::ReadAllBytes($pngPath)
$ms = New-Object System.IO.MemoryStream
$bw = New-Object System.IO.BinaryWriter($ms)
$bw.Write([uint16]0)   # reserved
$bw.Write([uint16]1)   # type: icon
$bw.Write([uint16]1)   # image count
$bw.Write([byte]0)     # width 256
$bw.Write([byte]0)     # height 256
$bw.Write([byte]0)     # palette
$bw.Write([byte]0)     # reserved
$bw.Write([uint16]1)   # planes
$bw.Write([uint16]32)  # bpp
$bw.Write([uint32]$png.Length)
$bw.Write([uint32]22)  # offset of PNG data
$bw.Write($png)
$bw.Close()
[System.IO.File]::WriteAllBytes($OutIco, $ms.ToArray())
Remove-Item $pngPath
Write-Host "icon written: $OutIco"
