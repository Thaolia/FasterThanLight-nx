# Captures the Ryujinx window to %TEMP%\ryujinx_shot.png (DPI-aware: GetWindowRect and
# CopyFromScreen otherwise return logical pixels and crop the capture on scaled displays).
# Usage from WSL: powershell.exe -NoProfile -ExecutionPolicy Bypass -File <windows path to this file>
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class W {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int L; public int T; public int R; public int B; }
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
}
"@
[W]::SetProcessDPIAware() | Out-Null
$p = Get-Process Ryujinx -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if (-not $p) { Write-Output "no Ryujinx window"; exit 1 }
Write-Output ("window: " + $p.MainWindowTitle)
[W]::SetForegroundWindow($p.MainWindowHandle) | Out-Null
Start-Sleep -Milliseconds 800
$r = New-Object W+RECT
[W]::GetWindowRect($p.MainWindowHandle, [ref]$r) | Out-Null
$w = $r.R - $r.L; $h = $r.B - $r.T
Write-Output ("rect: " + $r.L + "," + $r.T + " " + $w + "x" + $h)
$bmp = New-Object System.Drawing.Bitmap $w, $h
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($r.L, $r.T, 0, 0, $bmp.Size)
$out = Join-Path $env:TEMP "ryujinx_shot.png"
$bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
Write-Output ("saved " + $out)
