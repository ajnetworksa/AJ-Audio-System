# panel_standby.ps1 - put a picture, GIF or video on the panel's standby screen (AJ Panel 0.20.0+), or go back to the clock.
#   panel_standby.bat -panels 192.168.8.208 -file D:\x\logo.mp4                one file
#   panel_standby.bat -panels 192.168.8.208,192.168.8.134 -folder D:\x         picks the file whose name ends with the panel's
#                                                                              screen size (..._1280x800.mp4, ..._480x480.mp4)
#   ... -minutes 0                                                             show room: plays non-stop (default 30, then clock)
#   ... -noClock                                                               no small clock in the corner
#   panel_standby.bat -panels 192.168.8.208 -clear                             only the clock, as before
# Changes only this one setting. The same can be done on the panel: Settings > Look & screen > Standby screen.
param([string]$panels = "", [string]$file = "", [string]$folder = "", [int]$minutes = -1, [switch]$noClock, [switch]$clear)
$ADB = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $ADB)) { $ADB = "adb" }
$PKG = "com.ajnetwork.ajpanel"
if (-not $panels -or (-not $file -and -not $folder -and -not $clear)) { Write-Host "Give -panels <ip> and -file <file>, -folder <folder> or -clear" -ForegroundColor Yellow; exit 1 }
foreach ($ip in $panels.Split(",")) {
  $ip = $ip.Trim(); if (-not $ip) { continue }
  $dev = "$($ip):5555"; Write-Host "=== $ip ==="
  & $ADB connect $dev | Out-Null
  if ((& $ADB -s $dev get-state 2>$null) -ne "device") { Write-Host "  not reachable over adb" -ForegroundColor Yellow; continue }
  $m = [regex]::Match((& $ADB -s $dev shell dumpsys package $PKG | Out-String), "versionName=([0-9.]+)")
  if (-not $m.Success -or [version]$m.Groups[1].Value -lt [version]"0.20.0") { Write-Host "  needs AJ Panel 0.20.0 (panel has '$($m.Groups[1].Value)')" -ForegroundColor Yellow; continue }
  $cast = "am broadcast -f 32 -n $PKG/.BootReceiver -a $PKG.STANDBY"
  if ($clear) { Write-Host "  $((& $ADB -s $dev shell "$cast --ez clear true" | Out-String).Trim())"; continue }
  $src = $file
  if (-not $src) {
    $sz = [regex]::Matches((& $ADB -s $dev shell wm size | Out-String), "(\d+)x(\d+)")
    $a = [int]$sz[$sz.Count - 1].Groups[1].Value; $b = [int]$sz[$sz.Count - 1].Groups[2].Value
    $src = Get-ChildItem $folder -File | Where-Object { $_.BaseName -match "_($($a)x$($b)|$($b)x$($a))$" } | Select-Object -First 1 -ExpandProperty FullName
    if (-not $src) { Write-Host "  no file for screen $($a)x$($b) in $folder" -ForegroundColor Yellow; continue }
  }
  if (-not (Test-Path $src)) { Write-Host "  file not found: $src" -ForegroundColor Red; continue }
  $name = (Split-Path -Leaf $src) -replace '[^A-Za-z0-9._-]', '_'
  $dst = "/sdcard/Android/data/$PKG/files"
  & $ADB -s $dev shell "mkdir -p $dst" | Out-Null
  Write-Host "  copying $name ..."
  & $ADB -s $dev push $src "$dst/$name" | Out-Null
  $x = "--es file $name --ez small_clock $(if ($noClock) { 'false' } else { 'true' })"
  if ($minutes -ge 0) { $x += " --ei minutes $minutes" }
  $r = (& $ADB -s $dev shell "$cast $x" | Out-String)
  if ($r -match 'data="saved"') { Write-Host "  saved - shown after the standby time (Settings > Look & screen > Preview shows it now)" -ForegroundColor Green }
  else { Write-Host "  $($r.Trim())" -ForegroundColor Yellow }
}
