# zigbee_fw.ps1 - TEST: change the Zigbee radio firmware of ONE Judian panel (for Zigbee2MQTT), with backups and a way back.
# Read docs/zigbee.md "Radio firmware change" first. Test panel: S10A_EN 192.168.8.60 (a spare, not the X8/P8 in daily use).
#
#   zigbee_fw.bat                       = -probe. READ ONLY on the radio: backs up the radio's Zigbee network again,
#                                         identifies the radio (EZSP/stack version, board, IEEE, BOOTLOADER yes/no) and
#                                         copies any Tuya radio-firmware file it finds on the panel. Changes nothing.
#   zigbee_fw.bat -flash <file.gbl>     WRITES the radio: probe + backup first, asks you to type FLASH, then flashes the
#                                         .gbl through the radio's own bootloader (over AJ Panel's bridge, port 6638).
#                                         The bootloader itself is never touched, so another .gbl can always be flashed
#                                         as long as the new firmware answers on the serial line (see docs/zigbee.md).
#   zigbee_fw.bat -revert <file.gbl>    same as -flash, for going back (older EZSP v7 / Tuya image), then tells you how
#                                         to give the radio back to the Judian gateway (zigbee_test.bat -off)
#   zigbee_fw.bat -restorenet           WRITES the radio's network settings: puts the last zigbee_network.json back
#                                         (keeps PAN/channel/key so paired devices stay on the network)
#   zigbee_fw.bat -identify           READ ONLY: asks the radio "what are you?" in every way (EmberZNet at 115200/230400/460800,
#                                         Gecko bootloader, CPC, Spinel, router), with and without RTS/CTS - after a flash
#                                         that does not answer. Writes nothing.
#   zigbee_fw.bat -flash <file.gbl> -fromboot   for a radio that already sits in its bootloader (e.g. after
#                                         zigbee_swd.bat -erase): checks the bootloader answers, uses the last network
#                                         backup on this PC, flashes through the bootloader.
#   zigbee_fw.bat -routercmd "network status"  talks to a radio running the Z3 ROUTER firmware (text command line at
#                                         115200, no flow control): version | info | network status | network steer |
#                                         network leave | help. Read only except "network leave"/"network steer".
#   zigbee_fw.bat -flash <file.gbl> -fromrouter  from the router firmware back to a .gbl: sends "bootloader reboot",
#                                         then flashes through the bootloader like -fromboot.
#   -panel <ip>   REQUIRED (no default, so a panel in daily use is never flashed by mistake)
#   -baud 115200 -flow rtscts|none         how the radio talks NOW (default: Tuya firmware = 115200 + rtscts)
#   -newbaud / -newflow                    how the NEW firmware talks after -flash/-revert (default: same as now)
#
# Before you start: the Judian gateway app must be off (zigbee_test.bat -on done) and Home Assistant must NOT use this
# radio (disable ZHA / stop Zigbee2MQTT). Needs AJ Panel 0.9.7+ and Python 3 on this PC (tools\.zigpy-venv).
# Output: tools\zigbee_backup\<ip>_fw_<date>\  (git-ignored; zigbee_network.json holds the network key - keep it private)
param([string]$panel = "", [string]$flash = "", [string]$revert = "", [switch]$restorenet, [switch]$probe, [switch]$identify,
      [int]$baud = 115200, [ValidateSet("rtscts", "none")][string]$flow = "rtscts",
      [int]$newbaud = 0, [string]$newflow = "", [switch]$fromboot, [string]$routercmd = "", [switch]$fromrouter)
if (-not $panel) { Write-Host "Say which panel: zigbee_fw.bat -panel 192.168.8.60  (S10A_EN test panel)" -ForegroundColor Red; exit 1 }
if ($newbaud -le 0) { $newbaud = $baud }
if (-not $newflow) { $newflow = $flow }
if ($newflow -notin @("rtscts", "none")) { Write-Host "-newflow must be rtscts or none"; exit 1 }
$ErrorActionPreference = "Continue"
$GW = "com.judian.gateway.c6"
$ADB = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $ADB)) { $ADB = "adb" }
$dev = "$($panel):5555"
$root = Join-Path $PSScriptRoot "zigbee_backup"
$sock = "socket://$($panel):6638"
$venv = Join-Path $PSScriptRoot ".zigpy-venv"
$vpy = Join-Path $venv "Scripts\python.exe"

function A([string]$cmd) { (& $ADB -s $dev shell $cmd 2>&1 | Out-String).Trim() }
function Cfg([string]$extras) { A "am broadcast -n com.ajnetwork.ajpanel/.BootReceiver -a com.ajnetwork.ajpanel.CONFIG $extras" | Out-Null }
function Info { try { Invoke-RestMethod "http://$($panel):8766/api/info" -TimeoutSec 5 } catch { $null } }
function Stop-Here([string]$msg) { Write-Host $msg -ForegroundColor Red; Cfg "--es zigbee_allow ha --es zigbee_flow $flow --ei zigbee_baud $baud"; exit 1 }

function Py {
  $cfgFile = Join-Path $venv "pyvenv.cfg"
  $here = (Test-Path $cfgFile) -and ((Get-Content $cfgFile -Raw) -like "*$venv*")
  if (-not (Test-Path $vpy) -or -not $here) {
    Write-Host "Python tools missing or installed in another folder - run zigbee_test.bat -panel $panel -netbackup once (it (re)installs them), then run this again." -ForegroundColor Yellow
    exit 1
  }
  & $vpy -m pip install -q --upgrade zigpy-cli bellows universal-silabs-flasher 2>&1 | Out-String | Write-Host
  return $vpy
}

function Probe([string]$dir, [int]$b) {
  $py = Py
  Write-Host "  identifying the radio ..."
  & $py (Join-Path $PSScriptRoot "zigbee_fw_probe.py") $sock $b 2>&1 | Tee-Object (Join-Path $dir "radio_probe.txt") | Out-Host
  $r = Get-Content (Join-Path $dir "radio_probe.txt") -Raw -ErrorAction SilentlyContinue
  if ($r -match "RESULT bootloader=yes") { return "yes" }
  if ($r -match "RESULT bootloader=none") { return "none" }
  return "unknown"
}

function NetBackup([string]$dir) {
  $z = Join-Path $venv "Scripts\zigpy.exe"
  $nb = Join-Path $dir "zigbee_network.json"
  Write-Host "  backing up the radio's Zigbee network ..."
  & $z radio --baudrate $baud ezsp $sock backup $nb 2>&1 | Out-File (Join-Path $dir "radio_backup_log.txt") -Encoding utf8
  return (Test-Path $nb)
}

function Flasher([string]$dir, [string]$fw) {
  $exe = Join-Path $venv "Scripts\universal-silabs-flasher.exe"
  $help = (& $exe --help 2>&1 | Out-String)
  $log = Join-Path $dir "flash_log.txt"
  if ($fromboot) {
    & $exe --device $sock --probe-methods "bootloader:115200" flash --firmware $fw 2>&1 | Tee-Object $log | Out-Host
  } elseif ($help -match "--probe-methods") {
    & $exe --device $sock --probe-methods "ezsp:$baud" flash --firmware $fw 2>&1 | Tee-Object $log | Out-Host
  } else {
    & $exe --device $sock --probe-method ezsp flash --firmware $fw --allow-cross-flashing 2>&1 | Tee-Object $log | Out-Host
  }
  return $LASTEXITCODE
}

# ---------------------------------------------------------------- checks (read only)
& $ADB connect $dev | Out-Null
if ((& $ADB -s $dev get-state 2>$null) -ne "device") { Write-Host "Cannot reach $dev over adb." -ForegroundColor Red; exit 1 }
$i = Info
if (-not $i) { Write-Host "AJ Panel does not answer on $($panel):8766." -ForegroundColor Red; exit 1 }
if ("$($i.version)" -notmatch "^(0\.9\.([7-9]|\d\d)|0\.\d\d|[1-9]\.)") { Write-Host "AJ Panel 0.9.7 or newer is needed (panel has $($i.version))." -ForegroundColor Red; exit 1 }
if ((A "pm list packages -d | grep -c $GW") -ne "1") { Write-Host "The Judian gateway app still uses the radio - run zigbee_test.bat -on first." -ForegroundColor Red; exit 1 }
if ("$($i.zigbee_bridge)" -like "connected to*") {
  Write-Host "Home Assistant is using this radio now ($($i.zigbee_bridge))." -ForegroundColor Red
  Write-Host "Disable it first: HA -> Settings -> Devices & services -> Zigbee Home Automation -> (three dots) Disable  (or stop the Zigbee2MQTT add-on)."
  exit 1
}

$dir = Join-Path $root ("$($panel)_fw_" + (Get-Date -Format "yyyyMMdd_HHmmss"))
New-Item -ItemType Directory -Force $dir | Out-Null
Write-Host "Panel $panel  AJ Panel $($i.version)  -> $dir"
Cfg "--ez zigbee_bridge true --es zigbee_allow any --es zigbee_flow $flow --ei zigbee_baud $baud"; Start-Sleep 4

function RouterCmd([string]$cmd, [int]$waitMs = 2500) {
  # text command to the Z3 router firmware's mini command line, through the panel's bridge
  try {
    $c = New-Object System.Net.Sockets.TcpClient($panel, 6638); $st = $c.GetStream(); $st.ReadTimeout = 500
    $b = [Text.Encoding]::ASCII.GetBytes("`r`n$cmd`r`n"); $st.Write($b, 0, $b.Length)
    $buf = New-Object byte[] 4096; $txt = ""; $end = (Get-Date).AddMilliseconds($waitMs)
    while ((Get-Date) -lt $end) { try { $n = $st.Read($buf, 0, $buf.Length); if ($n -gt 0) { $txt += [Text.Encoding]::ASCII.GetString($buf, 0, $n) } } catch { } }
    $c.Close(); return $txt
  } catch { return "(no connection to $($panel):6638 - $_)" }
}
if ($fromrouter) { $fromboot = $true }
if ($routercmd -or ($fromrouter -and $flash)) {
  Cfg "--es zigbee_flow none --ei zigbee_baud 115200"; Start-Sleep 8
}
if ($routercmd) {
  $r = RouterCmd $routercmd
  $r | Out-File (Join-Path $dir "router_cmd.txt") -Encoding utf8
  Write-Host "`nrouter> $routercmd`n$r"
  if (-not $r.Trim()) { Write-Host "(no answer - is the router firmware running? try: -routercmd version)" -ForegroundColor Yellow }
  Cfg "--es zigbee_allow ha"; exit 0
}
if ($fromrouter -and $flash) {
  Write-Host "  asking the router firmware to start its bootloader ..."
  $r = RouterCmd "bootloader reboot" 3000
  $r | Out-File (Join-Path $dir "router_bootloader.txt") -Encoding utf8
  Write-Host "  router said: $($r.Trim())"
  Start-Sleep 3
}

if ($identify) {
  $py = Py
  $exe = Join-Path $venv "Scripts\universal-silabs-flasher.exe"
  $methods = "ezsp:115200,bootloader:115200,ezsp:460800,ezsp:230400,cpc:460800,cpc:115200,spinel:460800,router:115200"
  $seen = @()
  foreach ($fl in @("rtscts", "none")) {
    Write-Host "`n  asking the radio with flow control $fl ..."
    Cfg "--es zigbee_flow $fl --ei zigbee_baud 115200"; Start-Sleep 5
    $out = Join-Path $dir "identify_$fl.txt"
    & $exe --device $sock --probe-methods $methods probe 2>&1 | Tee-Object $out | Out-Host
    $ii = Info; if ($ii) { "bridge: $($ii.zigbee_bridge) | serial $($ii.zigbee_serial) | radio->PC $($ii.zigbee_rx) B, PC->radio $($ii.zigbee_tx) B" | Tee-Object -Append $out | Out-Host }
    $t = Get-Content $out -Raw -ErrorAction SilentlyContinue
    if ($t -match "Detected ([A-Za-z_.]+)[^\r\n]*") { $seen += "$fl -> $($Matches[0])"; Write-Host "  $fl -> $($Matches[0])" -ForegroundColor Green }
    else { $seen += "$fl -> no answer"; Write-Host "  $fl -> no answer" -ForegroundColor Yellow }
  }
  $seen | Out-File (Join-Path $dir "identify_summary.txt") -Encoding utf8
  Cfg "--es zigbee_flow $flow --ei zigbee_baud $baud --es zigbee_allow ha"
  Write-Host "`nNothing was written to the radio. Send me $dir (identify_*.txt)."
  exit 0
}

# Tuya radio-firmware files the gateway may have kept (the way back to the exact original firmware, if found)
Write-Host "  looking for Tuya radio-firmware files on the panel ..."
$found = A "for d in /sdcard /storage/emulated/0 /data/local/tmp /tuya /tmp /vendor/etc /vendor/firmware /system/etc; do find `$d -maxdepth 4 \( -iname '*ncp*' -o -iname '*.ota' -o -iname '*.gbl' -o -iname '*.ebl' \) 2>/dev/null; done"
$found | Out-File (Join-Path $dir "tuya_firmware_files.txt") -Encoding utf8
foreach ($f in ($found -split "`n" | Where-Object { $_.Trim() -and $_ -notmatch "_flag$" })) {
  & $ADB -s $dev pull $f.Trim() (Join-Path $dir "tuya_fw") 2>&1 | Out-Null
}
if (Test-Path (Join-Path $dir "tuya_fw")) { Write-Host "  copied Tuya firmware file(s) -> $dir\tuya_fw  (keep them: they are the way back)" -ForegroundColor Green }
else { Write-Host "  no Tuya radio-firmware file on the panel (the gateway downloads it from the Tuya cloud only when updating)." }

if ($fromboot -and $flash) {
  # radio has no application: only the Gecko bootloader answers (115200, no flow control)
  Cfg "--es zigbee_flow none --ei zigbee_baud 115200"
  $exe = Join-Path $venv "Scripts\universal-silabs-flasher.exe"; $null = Py
  $bl = "unknown"
  foreach ($try in 1..3) {
    Start-Sleep 8   # the bridge needs a few seconds after switching flow control
    $pb = Join-Path $dir "bootloader_probe_$try.txt"
    & $exe --device $sock --probe-methods "bootloader:115200" probe 2>&1 | Out-File $pb -Encoding utf8
    if ((Get-Content $pb -Raw -ErrorAction SilentlyContinue) -match "(?i)Detected.*bootloader") { $bl = "yes"; Write-Host "  bootloader answered (try $try)" -ForegroundColor Green; break }
    Write-Host "  bootloader did not answer yet (try $try of 3)" -ForegroundColor Yellow
  }
  $prev = Get-ChildItem $root -Recurse -Filter zigbee_network.json -ErrorAction SilentlyContinue | Sort-Object LastWriteTime | Select-Object -Last 1
  $net = [bool]$prev
  if ($net) { Copy-Item $prev.FullName (Join-Path $dir "zigbee_network_used.json"); Write-Host "  using the last network backup: $($prev.FullName)" }
} else {
  $bl = Probe $dir $baud
  $net = NetBackup $dir
}
Write-Host ("  network backup: " + $(if ($net) { "OK ($dir\zigbee_network.json)" } else { "FAILED (see radio_backup_log.txt)" }))

if ($restorenet) {
  $last = Get-ChildItem $root -Recurse -Filter zigbee_network.json | Where-Object { $_.DirectoryName -ne $dir } | Sort-Object LastWriteTime | Select-Object -Last 1
  if (-not $last) { Stop-Here "No earlier zigbee_network.json found." }
  $ans = Read-Host "Write the network from $($last.FullName) into the radio? (y/n)"
  if ($ans -eq "y") {
    $z = Join-Path $venv "Scripts\zigpy.exe"
    & $z radio --baudrate $baud ezsp $sock restore $last.FullName 2>&1 | Tee-Object (Join-Path $dir "radio_restore_log.txt") | Out-Host
  }
  Cfg "--es zigbee_allow ha"; exit 0
}

$fw = if ($flash) { $flash } elseif ($revert) { $revert } else { "" }
if (-not $fw) {
  Cfg "--es zigbee_allow ha"
  Write-Host "`nProbe done - nothing was written to the radio. Send me $dir\radio_probe.txt (no secrets in it)."
  if ($bl -eq "none") { Write-Host "This radio has NO serial bootloader: it can only be reflashed with an SWD debugger (panel opened). Do not try -flash." -ForegroundColor Yellow }
  exit 0
}

# ---------------------------------------------------------------- flashing (writes the radio)
if (-not (Test-Path $fw)) { Stop-Here "Firmware file not found: $fw" }
if ($fw -notmatch "\.gbl$") { Stop-Here "Only .gbl files (Gecko bootloader images) are accepted." }
if ($bl -ne "yes") { Stop-Here "The radio did not report a bootloader (result: $bl) - NOT flashing. Send me radio_probe.txt." }
if (-not $net) { Stop-Here "No fresh network backup - NOT flashing. Send me radio_backup_log.txt." }
Copy-Item $fw $dir
Write-Host "`nAbout to flash $(Split-Path $fw -Leaf) into the Zigbee radio of $panel." -ForegroundColor Yellow
Write-Host "Keep the panel powered. Afterwards the radio expects $newbaud baud, flow control $newflow (must match the firmware)."
$ans = Read-Host "Type FLASH to continue"
if ($ans -ne "FLASH") { Stop-Here "Cancelled - nothing was written." }

Write-Host "  bridge: no flow control while flashing (the bootloader does not use RTS/CTS) ..."
Cfg "--es zigbee_flow none --ei zigbee_baud 115200"; Start-Sleep 8
$code = Flasher $dir $fw
Write-Host "  bridge: $newbaud baud, flow $newflow for the new firmware ..."
Cfg "--es zigbee_flow $newflow --ei zigbee_baud $newbaud"; Start-Sleep 6
$after = Join-Path $dir "after"; New-Item -ItemType Directory -Force $after | Out-Null
$bl2 = Probe $after $newbaud
Cfg "--es zigbee_allow ha"
if ($code -ne 0) {
  Write-Host "`nThe flasher reported an error (exit $code) - see $dir\flash_log.txt. Do not unplug the panel; send me the folder." -ForegroundColor Red
  Write-Host "If the radio stays in its bootloader, flashing the same or another .gbl again usually works."
  exit 1
}
if ((Split-Path $fw -Leaf) -match "router") {
  Cfg "--es zigbee_allow any"; Start-Sleep 6    # the bridge was just locked to Home Assistant again
  $r = RouterCmd "version" 4000
  Cfg "--es zigbee_allow ha"
  Write-Host "`nRouter firmware flashed. It does not speak EZSP (that is normal); its command line says:`n$r"
  Write-Host "Next: Zigbee2MQTT -> Permit join; the router joins by itself within ~30 s. Check: zigbee_fw.bat -panel $panel -routercmd `"network status`""
  Write-Host "Way back: zigbee_fw.bat -panel $panel -flash <ncp .gbl> -fromrouter -newflow none"
  exit 0
}
if ((Get-Content (Join-Path $after "radio_probe.txt") -Raw) -notmatch "EZSP protocol") {
  Write-Host "`nFlashed, but the new firmware does not answer as EZSP at $newbaud/$newflow. Try the other flow/baud:" -ForegroundColor Yellow
  Write-Host "  zigbee_fw.bat -probe -baud 115200 -flow none      (or -baud 460800). Send me the folder."
  Write-Host "  The bridge now stays on $newbaud/$newflow; the panel app setting is kept until you change it."
  exit 1
}
Write-Host "`nDone - the radio runs the new firmware (see $after\radio_probe.txt)." -ForegroundColor Green
if ($revert) { Write-Host "To give the radio back to the Judian gateway / Smart Life: zigbee_test.bat -off" }
else { Write-Host "Next: zigbee_fw.bat -restorenet (keep the old network) or set up Zigbee2MQTT as in docs/zigbee.md." }
