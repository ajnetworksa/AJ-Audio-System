# zigbee_swd.ps1 - READ ONLY: talk to a panel's Zigbee module (Tuya TYZS13 = EFR32MG13P) over SWD with an ST-Link V2.
# docs/zigbee.md "S10A opened". Wiring: ST-Link pin 2 SWCLK -> module pad 18, pin 4 SWDIO -> pad 19, pin 6 GND -> GND.
# ST-Link 3.3 V / 5 V pins stay unconnected; the panel must be powered (module pad 30 = 3.3 V).
#
#   zigbee_swd.bat          READ ONLY: checks the ST-Link, connects, shows the chip, saves a full copy of the module's
#                           memory (main flash, bootloader area, user data, lock bits). Writes NOTHING to the module.
#   zigbee_swd.bat -erase   WRITES: full backup first (as above), asks you to type ERASE, then erases ONLY the broken
#                           application at 0x00000-0x37000 of the main flash. Kept: the Gecko bootloader (separate
#                           bootloader area 0x0FE10000) and the token pages at the end of the flash. With no application
#                           the bootloader stays awake on the serial line, so the right firmware can then be flashed with
#                           zigbee_fw.bat -panel <ip> -flash <MG13 image>.gbl (no probes needed for that).
#   -name <text>            name of the backup folder (default s10a)
#   -speed <kHz>            SWD speed (default 1000; try 200 if the probes are wobbly)
#
# Needs: internet once (downloads xPack OpenOCD 0.12.0-7, a free open-source tool, into tools\.openocd - git-ignored).
# Output: tools\zigbee_backup\swd_<name>_<date>\  (git-ignored; the dump holds the Zigbee network key - keep it private)
param([string]$name = "s10a", [int]$speed = 1000, [switch]$erase)
$ErrorActionPreference = "Continue"
$ver = "0.12.0-7"
$tools = Join-Path $PSScriptRoot ".openocd"
$exe = Get-ChildItem -Path $tools -Recurse -Filter openocd.exe -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $exe) {
    Write-Host "Downloading xPack OpenOCD $ver (one time)..." -ForegroundColor Cyan
    New-Item -ItemType Directory -Force -Path $tools | Out-Null
    $zip = Join-Path $tools "openocd.zip"
    $url = "https://github.com/xpack-dev-tools/openocd-xpack/releases/download/v$ver/xpack-openocd-$ver-win32-x64.zip"
    try { [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12; Invoke-WebRequest -Uri $url -OutFile $zip -UseBasicParsing }
    catch { Write-Host "Download failed: $_" -ForegroundColor Red; exit 1 }
    Expand-Archive -Path $zip -DestinationPath $tools -Force
    Remove-Item $zip
    $exe = Get-ChildItem -Path $tools -Recurse -Filter openocd.exe | Select-Object -First 1
    if (-not $exe) { Write-Host "openocd.exe not found after unpacking" -ForegroundColor Red; exit 1 }
}
$ocd = $exe.FullName
$scripts = Join-Path (Split-Path (Split-Path $ocd)) "openocd\scripts"
if (-not (Test-Path $scripts)) { $scripts = Join-Path (Split-Path (Split-Path $ocd)) "share\openocd\scripts" }

$stamp = Get-Date -Format "yyyyMMdd_HHmmss"
$out = Join-Path $PSScriptRoot "zigbee_backup\swd_$($name)_$stamp"
New-Item -ItemType Directory -Force -Path $out | Out-Null
$log = Join-Path $out "swd_log.txt"
function Say($t, $c = "Gray") { Write-Host $t -ForegroundColor $c; Add-Content -Path $log -Value $t }

Say "== 1. ST-Link on USB ==" "Cyan"
$st = Get-PnpDevice -PresentOnly -ErrorAction SilentlyContinue | Where-Object { $_.InstanceId -match "VID_0483&PID_37(48|4B|52)" }
if (-not $st) { Say "No ST-Link found on USB. Plug it in (try another USB port / cable) and run again." "Red"; exit 1 }
$st | ForEach-Object { Say ("  " + $_.FriendlyName + "  status=" + $_.Status + "  " + $_.InstanceId) }
if (-not ($st | Where-Object { $_.Status -eq "OK" })) {
    Say "  Driver missing - Windows sees the ST-Link but cannot use it. Install ONE of these, then unplug/replug and run again:" "Yellow"
    Say "   a) ST's ST-Link USB driver 'STSW-LINK009' (st.com, free; unzip, run dpinst_amd64.exe), or" "Yellow"
    Say "   b) Zadig (zadig.akeo.ie): Options > List All Devices > 'STM32 STLink' > driver WinUSB > Install Driver." "Yellow"
    exit 1
}

function Ocd($cmds, $tag) {
    $a = @("-s", $scripts, "-f", "interface/stlink.cfg", "-c", "adapter speed $speed",
           "-f", "target/efm32.cfg", "-c", "init", "-c", "halt") + $cmds + @("-c", "resume", "-c", "shutdown")   # resume: else the radio stays frozen until a power cut
    # Start-Process keeps OpenOCD's messages (it writes them to stderr) as plain text - PowerShell 5 mangles them otherwise
    $q = $a | ForEach-Object { if ($_ -match '[\s"]') { '"' + ($_ -replace '"', '\"') + '"' } else { $_ } }
    $e1 = Join-Path $env:TEMP "ocd_out.txt"; $e2 = Join-Path $env:TEMP "ocd_err.txt"
    Start-Process -FilePath $ocd -ArgumentList $q -NoNewWindow -Wait -RedirectStandardOutput $e1 -RedirectStandardError $e2
    $o = (Get-Content $e1 -Raw -ErrorAction SilentlyContinue) + (Get-Content $e2 -Raw -ErrorAction SilentlyContinue)
    Add-Content -Path $log -Value "---- $tag ----`n$o"
    return $o
}

Say "== 2. Connect and identify (read only) ==" "Cyan"
$o = Ocd @("-c", "flash banks", "-c", "flash probe 0", "-c", "mdw 0x0FE081F0 4", "-c", "mdw 0x0FE04000 1", "-c", "mdw 0x0FE041FC 1") "identify"
($o -split "`n") | Where-Object { $_ -match "efm32|EFR32|MG13|flash|0x0fe0|Error|error|target|voltage|Target voltage" } | Select-Object -First 25 | ForEach-Object { Say ("  " + $_.Trim()) }
if ($o -notmatch "(?i)Examination succeed|detected part|halted due to") {
    Say "Could not talk to the module. Check: panel powered (pad 30 = 3.3 V), SWCLK on pad 18, SWDIO on pad 19, GND clipped," "Red"
    Say "probes pressed firmly; or try: zigbee_swd.bat -speed 200. If it keeps failing the debug port may be locked - send swd_log.txt." "Red"
    exit 1
}

Say "== 3. Full backup (read only) ==" "Cyan"
$parts = @(@("main_flash.bin", "0x00000000", "0x80000"), @("bootloader.bin", "0x0FE10000", "0x8000"),
           @("userdata.bin", "0x0FE00000", "0x800"), @("lockbits.bin", "0x0FE04000", "0x800"))
foreach ($p in $parts) {
    $f = (Join-Path $out $p[0]) -replace "\\", "/"
    $o = Ocd @("-c", "dump_image `"$f`" $($p[1]) $($p[2])") $p[0]
    if ((Test-Path $f) -and (Get-Item $f).Length -gt 0) {
        $b = [IO.File]::ReadAllBytes($f); $ff = ($b | Where-Object { $_ -eq 0xFF }).Count; $zz = ($b | Where-Object { $_ -eq 0 }).Count
        $h = (Get-FileHash $f -Algorithm SHA256).Hash.Substring(0, 16)
        Say ("  {0,-16} {1,7} bytes  empty(FF)={2,3}%  zero={3,3}%  sha256={4}" -f $p[0], $b.Length, [int](100 * $ff / $b.Length), [int](100 * $zz / $b.Length), $h) "Green"
    } else { Say ("  {0,-16} could not be read (see swd_log.txt)" -f $p[0]) "Yellow" }
}
if ($erase) {
    Say ""
    Say "== 4. Erase the broken application (WRITES) ==" "Cyan"
    $mf = Join-Path $out "main_flash.bin"
    if (-not (Test-Path $mf) -or (Get-Item $mf).Length -ne 524288) { Say "No complete backup of the main flash - not erasing. Press the probes firmly and run again." "Red"; exit 1 }
    Say "This erases 0x00000-0x37000 of the module's main flash (the wrong firmware). Bootloader and tokens stay." "Yellow"
    $ans = Read-Host "Type ERASE to continue"
    if ($ans -ne "ERASE") { Say "Not erased." "Yellow"; exit 0 }
    $o = Ocd @("-c", "flash erase_address 0x00000000 0x37000", "-c", "mdw 0x00000000 4", "-c", "mdw 0x00036ff0 4", "-c", "reset run") "erase"
    ($o -split "`n") | Where-Object { $_ -match "erased|0x00000000:|0x00036ff0:|Error|error" } | ForEach-Object { Say ("  " + $_.Trim()) }
    if ($o -match "0x00000000: ffffffff ffffffff ffffffff ffffffff" -and $o -match "0x00036ff0: ffffffff ffffffff ffffffff ffffffff") {
        Say "Erased OK. Remove the probes. Next: zigbee_fw.bat -panel <panel ip> -identify (should find the bootloader)." "Green"
    } else { Say "Erase not confirmed - send swd_log.txt (nothing else was touched)." "Red" }
    exit 0
}
Say ""
Say "Done - nothing was written to the module. Folder: $out" "Cyan"
Say "Send me swd_log.txt from that folder (no secrets in the log; keep the .bin files private)." "Cyan"
