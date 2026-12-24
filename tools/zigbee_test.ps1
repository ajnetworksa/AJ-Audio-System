# zigbee_test.ps1 - TEST: use a Judian panel's built-in Zigbee radio with Home Assistant ZHA (see docs/zigbee.md).
#
#   zigbee_test.bat                 BACKUP only (changes nothing on the panel)
#   zigbee_test.bat -on             backup (if not done yet) -> stop + disable the Judian gateway app ->
#                                   AJ Panel bridge on (port 6638) -> backup of the radio's Zigbee network (zigpy)
#   zigbee_test.bat -netbackup      (after -on) only the radio-network backup again, into the newest backup folder
#   zigbee_test.bat -status         bridge state
#   zigbee_test.bat -off            undo: [put the Tuya network back into the radio] -> bridge off ->
#                                   re-enable the Judian gateway app -> reboot the panel
#   -panel 192.168.8.165            which panel (default X8)
#
# Needs AJ Panel 0.7.1+ on the panel. Backups go to tools\zigbee_backup\<ip>_<date>\ (git-ignored:
# zigbee_network.json holds the Zigbee network key - keep it private, do not send it to anyone).
# The radio-network backup/restore uses the open-source zigpy-cli (installed once into tools\.zigpy-venv from PyPI)
# and needs Python 3 on this PC; without Python that step is skipped (the file backup still runs).
param([string]$panel = "192.168.8.165", [switch]$on, [switch]$off, [switch]$status, [switch]$netbackup)
$ErrorActionPreference = "Continue"
$GW = "com.judian.gateway.c6"
$ADB = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $ADB)) { $ADB = "adb" }
$dev = "$($panel):5555"
$root = Join-Path $PSScriptRoot "zigbee_backup"
$sock = "socket://$($panel):6638"

function A([string]$cmd) { (& $ADB -s $dev shell $cmd 2>&1 | Out-String).Trim() }
function Cfg([string]$extras) { A "am broadcast -n com.ajnetwork.ajpanel/.BootReceiver -a com.ajnetwork.ajpanel.CONFIG $extras" | Out-Null }
function Info { try { Invoke-RestMethod "http://$($panel):8766/api/info" -TimeoutSec 5 } catch { $null } }
function LastBackup { Get-ChildItem $root -Directory -Filter "$($panel)_*" -ErrorAction SilentlyContinue | Sort-Object Name | Select-Object -Last 1 }

function Zigpy {
  $venv = Join-Path $PSScriptRoot ".zigpy-venv"
  $exe = Join-Path $venv "Scripts\zigpy.exe"
  # a venv only works where it was created: after the project folder moved (Smart Tuya\AJ-Audio-System -> AJ\aj-audio)
  # its zigpy.exe still points to the old path and cannot start -> rebuild it here
  $cfgFile = Join-Path $venv "pyvenv.cfg"
  $here = (Test-Path $cfgFile) -and ((Get-Content $cfgFile -Raw) -like "*$venv*")
  if ((Test-Path $exe) -and $here) { return $exe }
  if (Test-Path $exe) { Write-Host "  Python tools were installed in another folder (project moved) - reinstalling them here ..." -ForegroundColor Yellow }
  # find a REAL Python 3 (Windows has a fake "python" that only opens the Microsoft Store)
  $py = $null
  foreach ($cs in @("py -3", "python", "python3")) {
    $c = $cs.Split(" ")
    $cmd = Get-Command $c[0] -ErrorAction SilentlyContinue
    if (-not $cmd -or $cmd.Source -like "*\WindowsApps\*") { continue }
    $a = @($c | Select-Object -Skip 1)
    $v = (& $c[0] @a -c "import sys; print(sys.version_info[0])" 2>$null | Out-String).Trim()
    if ($v -eq "3") { $py = $c; break }
  }
  if (-not $py) {
    Write-Host "  Python 3 is not installed on this PC." -ForegroundColor Yellow
    Write-Host "  Install it from https://www.python.org/downloads/ (tick 'Add python.exe to PATH'), then run: zigbee_test.bat -netbackup" -ForegroundColor Yellow
    return $null
  }
  Write-Host "  installing zigpy-cli (once, from PyPI) with $($py -join ' ') ..."
  if (Test-Path $venv) { Remove-Item $venv -Recurse -Force -ErrorAction SilentlyContinue }
  $a = @($py | Select-Object -Skip 1)
  & $py[0] @a -m venv $venv 2>&1 | Out-String | Write-Host
  $vpy = Join-Path $venv "Scripts\python.exe"
  if (-not (Test-Path $vpy)) { Write-Host "  could not create $venv (see above)." -ForegroundColor Yellow; return $null }
  & $vpy -m pip install -q --upgrade pip zigpy-cli bellows 2>&1 | Out-String | Write-Host
  if (Test-Path $exe) { return $exe }
  Write-Host "  zigpy-cli install failed (see above) - radio-network backup skipped." -ForegroundColor Yellow
  return $null
}

function Backup {
  $dir = Join-Path $root ("$($panel)_" + (Get-Date -Format "yyyyMMdd_HHmmss"))
  New-Item -ItemType Directory -Force $dir | Out-Null
  Write-Host "Backup -> $dir"
  # Tuya Zigbee host files (device list, network flags, radio-firmware backups)
  & $ADB -s $dev pull /storage/emulated/0/.jd-tuya (Join-Path $dir "jd-tuya") 2>&1 | Out-Null
  A "ls -laR /storage/emulated/0/.jd-tuya; echo; ls -la /storage/emulated/0/" | Out-File (Join-Path $dir "files.txt") -Encoding utf8
  A "dumpsys package $GW" | Out-File (Join-Path $dir "gateway_package.txt") -Encoding utf8
  A "pm list packages -d; echo; pm list packages -e | grep -i judian" | Out-File (Join-Path $dir "packages.txt") -Encoding utf8
  A "getprop" | Out-File (Join-Path $dir "getprop.txt") -Encoding utf8
  A "stty -F /dev/ttyS3 -a; ls -lZ /dev/ttyS3" | Out-File (Join-Path $dir "ttyS3.txt") -Encoding utf8
  A "settings list global; settings list secure; settings list system" | Out-File (Join-Path $dir "settings.txt") -Encoding utf8
  # app data of the gateway app (Android asks on the PANEL screen: tap "Back up my data", no password)
  Write-Host "  app data: if the panel shows 'Full backup', tap 'Back up my data' on the panel (waits max 60 s)..."
  $ab = Join-Path $dir "gateway_app.ab"
  $j = Start-Job { param($a, $d, $f, $g) & $a -s $d backup -f $f -noapk $g } -ArgumentList $ADB, $dev, $ab, $GW
  Wait-Job $j -Timeout 60 | Out-Null; Stop-Job $j; Remove-Job $j -Force
  $n = (Get-ChildItem (Join-Path $dir "jd-tuya") -Recurse -File -ErrorAction SilentlyContinue).Count
  $abSize = if (Test-Path $ab) { (Get-Item $ab).Length } else { 0 }
  Write-Host ("  jd-tuya files: $n   gateway app data: " + $(if ($abSize -gt 1024) { "$abSize bytes" } else { "not available (app does not allow it - the Tuya cloud keeps that part)" }))
  if ($n -eq 0) {
    # the .jd-tuya folder exists but holds only empty bin/log/temp folders = this gateway was never added to Smart Life
    # (e.g. P8: GatewayActive=false) -> nothing Tuya-side to back up. Missing folder = something else is wrong -> stop.
    if ((Get-Content (Join-Path $dir "files.txt") -Raw) -match "\.jd-tuya:") {
      Write-Host "  Tuya folder is empty: this panel's gateway was never added to Smart Life - nothing Tuya-side to back up." -ForegroundColor Yellow
    } else { Write-Host "  WARNING: no Tuya Zigbee folder found - stop here and send me files.txt" -ForegroundColor Red; exit 1 }
  }
  return $dir
}

function NetBackup([string]$dir) {
  $z = Zigpy; if (-not $z) { return }
  Write-Host "  reading the radio (zigpy info) ..."
  # the network key stays in the (git-ignored) file only - never on screen, where it ends up in photos and chats
  & $z radio --baudrate 115200 ezsp $sock info 2>&1 | Tee-Object (Join-Path $dir "radio_info.txt") |
    ForEach-Object { if ("$_" -match "^\s*(Network key|TC link key|Key)\s*:") { ("$_" -replace ":\s.*$", ":  (hidden - see radio_info.txt)") } else { $_ } }
  Write-Host "  backing up the radio's Zigbee network (PAN, channel, keys) ..."
  $nb = Join-Path $dir "zigbee_network.json"
  & $z radio --baudrate 115200 ezsp $sock backup $nb 2>&1 | Tee-Object (Join-Path $dir "radio_backup_log.txt") | Out-Null
  if (Test-Path $nb) { Write-Host "  radio network saved: $nb" -ForegroundColor Green }
  elseif ((Get-Content (Join-Path $dir "radio_backup_log.txt") -Raw -ErrorAction SilentlyContinue) -match "NetworkNotFormed|not formed|not part of a network|NOT_JOINED") {
    # a radio that never formed a network has nothing to back up - that is fine (no Tuya devices can be lost)
    "radio had no Zigbee network when backed up (never used) - nothing to restore" | Out-File (Join-Path $dir "no_network.txt") -Encoding utf8
    Write-Host "  the radio has no Zigbee network yet (never used) - nothing to back up, OK." -ForegroundColor Green
  }
  else { Write-Host "  radio network backup FAILED - see radio_backup_log.txt (send it to me). Do NOT set up ZHA yet." -ForegroundColor Red }
}

& $ADB connect $dev | Out-Null
if ((& $ADB -s $dev get-state 2>$null) -ne "device") { Write-Host "Cannot reach $dev over adb." -ForegroundColor Red; exit 1 }

if ($status) {
  $i = Info
  Write-Host "gateway app: $(A "pm list packages -d | grep -c $GW") (1 = disabled)"
  if ($i) { Write-Host "AJ Panel $($i.version): bridge = $($i.zigbee_bridge)  radio->HA $($i.zigbee_rx) B, HA->radio $($i.zigbee_tx) B" }
  exit 0
}

if ($off) {
  $b = LastBackup
  $nb = if ($b) { Join-Path $b.FullName "zigbee_network.json" } else { "" }
  if ($nb -and (Test-Path $nb)) {
    $ans = Read-Host "Put the original Tuya network back into the radio from $nb ? Needed if Home Assistant created its own network. (y/n)"
    if ($ans -eq "y") {
      Cfg "--ez zigbee_bridge true --es zigbee_allow any"; Start-Sleep 4
      $z = Zigpy
      if ($z) { & $z radio --baudrate 115200 ezsp $sock restore $nb 2>&1 | Tee-Object (Join-Path $b.FullName "radio_restore_log.txt") }
    }
  }
  Cfg "--ez zigbee_bridge false --es zigbee_allow ha"
  A "pm enable $GW" | Write-Host
  Write-Host "Rebooting the panel so the Judian gateway starts normally ..."
  & $ADB -s $dev reboot
  Write-Host "Done. Smart Life should show the gateway online again in 2-3 minutes."
  exit 0
}

if ($netbackup) {
  $b = LastBackup
  if (-not $b) { Write-Host "No backup folder yet - run zigbee_test.bat first." -ForegroundColor Red; exit 1 }
  Cfg "--ez zigbee_bridge true --es zigbee_allow any"; Start-Sleep 4
  NetBackup $b.FullName
  Cfg "--es zigbee_allow ha"
  if ((Test-Path (Join-Path $b.FullName "zigbee_network.json")) -or (Test-Path (Join-Path $b.FullName "no_network.txt"))) { Write-Host "OK - now you can add ZHA in Home Assistant (steps in docs/zigbee.md)." -ForegroundColor Green }
  exit 0
}

# default and -on: backup first
$v = A "dumpsys package com.ajnetwork.ajpanel | grep versionName"
Write-Host "Panel $panel  AJ Panel $v"
$dir = Backup

if (-not $on) { Write-Host "`nBackup done - nothing was changed on the panel. Next: zigbee_test.bat -on"; exit 0 }

# compare as numbers (0.17.4 is newer than 0.7.1 - the old text pattern did not know two-digit versions)
$vn = if ($v -match "versionName=(\d+)\.(\d+)\.?(\d*)") { [int]$Matches[1] * 1000000 + [int]$Matches[2] * 1000 + [int]("0" + $Matches[3]) } else { 0 }
if ($vn -lt 7001) { Write-Host "AJ Panel 0.7.1 or newer is needed (update the panel first)." -ForegroundColor Red; exit 1 }
$pre = Info
if ($pre -and "$($pre.zigbee_bridge)" -like "connected to*") {
  Write-Host "`nThis panel's radio is already in use by Home Assistant ($($pre.zigbee_bridge)) - nothing to do." -ForegroundColor Yellow
  Write-Host "Running -on again would push Home Assistant off the radio. To undo: zigbee_test.bat -off" -ForegroundColor Yellow
  exit 0
}
Write-Host "`nSwitching the radio over to AJ Panel ..."
A "am force-stop $GW" | Out-Null
A "pm disable-user --user 0 $GW" | Write-Host
Cfg "--ez zigbee_bridge true --es zigbee_allow any"     # 'any' only for the zigpy backup from this PC
Start-Sleep 5
$i = Info; Write-Host "bridge: $($i.zigbee_bridge)"
NetBackup $dir
Cfg "--es zigbee_allow ha"                              # back to: only Home Assistant may connect
Start-Sleep 2
$i = Info; Write-Host "bridge: $($i.zigbee_bridge)"
if (-not ((Test-Path (Join-Path $dir "zigbee_network.json")) -or (Test-Path (Join-Path $dir "no_network.txt")))) {
  Write-Host "`nThe radio is switched over, but its network is NOT backed up yet - do not add ZHA in Home Assistant yet." -ForegroundColor Red
  Write-Host "Check the error above (Python missing, or the radio did not answer: is Home Assistant/ZHA using this panel already?), then run: zigbee_test.bat -netbackup     (or undo everything: zigbee_test.bat -off)" -ForegroundColor Red
  exit 1
}
Write-Host @"

Next in Home Assistant: Settings -> Devices & services -> Add integration -> Zigbee Home Automation
  -> 'Enter manually' -> radio type 'EZSP' -> path $sock  baud 115200 (leave flow control as offered)
  -> network: if HA offers to keep/restore, keep this radio's settings; otherwise 'Create a network'.
Then pair your Zigbee devices in ZHA (reset each device). Undo everything: zigbee_test.bat -off
"@
