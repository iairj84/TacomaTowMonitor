# Taps the DHU window at client coords using real mouse events (SDL ignores
# posted mouse messages). The pointer is put back where it was afterwards.
# Usage: tools/dhu-tap.ps1 -X 400 -Y 240
param([int]$X, [int]$Y)
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class DhTap {
  [DllImport("user32.dll")] public static extern bool GetCursorPos(out POINT p);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int c);
  [DllImport("user32.dll")] public static extern bool ClientToScreen(IntPtr h, ref POINT p);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, uint dx, uint dy, uint d, IntPtr e);
  [StructLayout(LayoutKind.Sequential)] public struct POINT { public int X; public int Y; }
}
"@
$proc = Get-Process desktop-head-unit -ErrorAction SilentlyContinue |
  Where-Object { $_.MainWindowHandle -ne 0 } | Select-Object -First 1
if (-not $proc) { Write-Output "no visible DHU window"; exit 2 }
$h = $proc.MainWindowHandle

$saved = New-Object DhTap+POINT
[void][DhTap]::GetCursorPos([ref]$saved)

[void][DhTap]::ShowWindow($h, 9)
[void][DhTap]::SetForegroundWindow($h)
Start-Sleep -Milliseconds 250

$p = New-Object DhTap+POINT
$p.X = $X; $p.Y = $Y
[void][DhTap]::ClientToScreen($h, [ref]$p)
[void][DhTap]::SetCursorPos($p.X, $p.Y)
Start-Sleep -Milliseconds 80
[DhTap]::mouse_event(0x0002, 0, 0, 0, [IntPtr]::Zero)   # LEFTDOWN
Start-Sleep -Milliseconds 70
[DhTap]::mouse_event(0x0004, 0, 0, 0, [IntPtr]::Zero)   # LEFTUP
Start-Sleep -Milliseconds 120

[void][DhTap]::SetCursorPos($saved.X, $saved.Y)
Write-Output "tapped $X,$Y (screen $($p.X),$($p.Y))"
