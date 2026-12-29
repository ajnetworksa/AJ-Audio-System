# zigbee_z2m.ps1 - get a panel's Zigbee radio ready for Zigbee2MQTT and say exactly what to put in the add-on.
#   zigbee_z2m.bat -panel 192.168.8.20                     only Home Assistant (= the panel's music server address) may connect
#   zigbee_z2m.bat -panel 192.168.8.20 -ha 192.168.8.10    Zigbee2MQTT runs on another address
# STOP the Zigbee2MQTT add-on first. Asks the radio (reset + version, nothing is written into the radio) with and without
# RTS/CTS and changes only bridge settings in AJ Panel: on, speed, flow control, who may connect. No Python needed.
# Log: tools\zigbee_backup\<ip>_z2m.txt (no network key in it)
param([Parameter(Mandatory = $true)][string]$panel, [string]$ha = "")
$PKG = "com.ajnetwork.ajpanel"; $GW = "com.judian.gateway.c6"; $dev = "$($panel):5555"
$ADB = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $ADB)) { $ADB = "adb" }
$dir = Join-Path $PSScriptRoot "zigbee_backup"; New-Item -ItemType Directory -Force $dir | Out-Null
$log = Join-Path $dir "$($panel)_z2m.txt"
"==== $(Get-Date -Format s) panel $panel ha '$ha'" | Out-File -Append $log -Encoding utf8
function Say([string]$t, [string]$c = "Gray") { Write-Host $t -ForegroundColor $c; $t | Out-File -Append $log -Encoding utf8 }
function A([string]$cmd) { (& $ADB -s $dev shell $cmd 2>&1 | Out-String).Trim() }
function Cfg([string]$x) { A "am broadcast -f 32 -n $PKG/.BootReceiver -a $PKG.CONFIG $x" | Out-Null }
function Info { try { Invoke-RestMethod "http://$($panel):8766/api/info" -TimeoutSec 5 } catch { $null } }

# ---- ASH / EZSP (Silicon Labs UG101): just enough for "reset" and "which version are you"
function Crc([int[]]$d) { $c = 0xFFFF; foreach ($b in $d) { $c = $c -bxor ($b -shl 8); for ($k = 0; $k -lt 8; $k++) { if ($c -band 0x8000) { $c = (($c -shl 1) -bxor 0x1021) -band 0xFFFF } else { $c = ($c -shl 1) -band 0xFFFF } } }; $c }
function Rand([int[]]$d) { $r = 0x42; foreach ($b in $d) { $b -bxor $r; if ($r -band 1) { $r = ($r -shr 1) -bxor 0xB8 } else { $r = $r -shr 1 } } }
function Frame([int[]]$d) { $c = Crc $d; $o = @(); foreach ($b in ($d + @(($c -shr 8), ($c -band 255)))) { if (@(0x7E, 0x7D, 0x11, 0x13, 0x18, 0x1A) -contains $b) { $o += 0x7D; $o += ($b -bxor 0x20) } else { $o += $b } }; [byte[]]($o + 0x7E) }
function Frames([byte[]]$raw) {   # good frames only (checksum ok), without checksum
  $cur = @(); $esc = $false
  foreach ($b in $raw) {
    if ($b -eq 0x7E) { if ($cur.Count -ge 3) { $n = $cur.Count; $body = [int[]]$cur[0..($n - 3)]; if ((Crc $body) -eq (($cur[$n - 2] -shl 8) -bor $cur[$n - 1])) { , $body } }; $cur = @(); $esc = $false }
    elseif ($b -eq 0x1A) { $cur = @(); $esc = $false } elseif ($b -eq 0x11 -or $b -eq 0x13) { } elseif ($b -eq 0x7D) { $esc = $true }
    else { $cur += $(if ($esc) { $b -bxor 0x20 } else { [int]$b }); $esc = $false }
  }
}
function Read-For($st, [int]$ms, [scriptblock]$done) {
  $buf = New-Object byte[] 1024; $all = New-Object System.Collections.Generic.List[byte]; $end = (Get-Date).AddMilliseconds($ms)
  while ((Get-Date) -lt $end) {
    if ($st.DataAvailable) { $n = $st.Read($buf, 0, 1024); if ($n -le 0) { break }; for ($i = 0; $i -lt $n; $i++) { $all.Add($buf[$i]) }; if (& $done $all.ToArray()) { break } } else { Start-Sleep -Milliseconds 40 }
  }
  , $all.ToArray()
}
function Hex([byte[]]$b) { ($b | Select-Object -First 40 | ForEach-Object { $_.ToString("x2") }) -join " " }
function Ask {   # -> @{ kind = ezsp|bootloader|router|none|closed ; ver ; stack }
  try { $c = New-Object System.Net.Sockets.TcpClient; if (-not $c.ConnectAsync($panel, 6638).Wait(4000)) { return @{ kind = "closed" } } } catch { return @{ kind = "closed" } }
  try {
    $st = $c.GetStream()
    foreach ($try in 1..3) {
      $x = [byte[]](0x1A, 0xC0, 0x38, 0xBC, 0x7E); $st.Write($x, 0, 5); $st.Flush()
      $r = Read-For $st 2500 { param($b) @(Frames $b | Where-Object { $_[0] -eq 0xC1 }).Count -gt 0 }
      Say "    reset $try -> $($r.Length) bytes: $(Hex $r)" "DarkGray"
      if (@(Frames $r | Where-Object { $_[0] -eq 0xC1 }).Count) {
        $f = Frame (@(0x00) + @(Rand @(0, 0, 0, 13))); $st.Write($f, 0, $f.Length); $st.Flush()     # EZSP "version", we want 13
        $v = Read-For $st 2500 { param($b) @(Frames $b | Where-Object { ($_[0] -band 0x80) -eq 0 -and $_.Count -ge 8 }).Count -gt 0 }
        Say "    version -> $(Hex $v)" "DarkGray"
        foreach ($d in @(Frames $v)) { if (($d[0] -band 0x80) -eq 0 -and $d.Count -ge 8) { $p = @(Rand ([int[]]$d[1..($d.Count - 1)])); $s = $p[5] + 256 * $p[6]; return @{ kind = "ezsp"; ver = $p[3]; stack = "{0}.{1}.{2}.{3}" -f (($s -shr 12) -band 15), (($s -shr 8) -band 15), (($s -shr 4) -band 15), ($s -band 15) } } }
        return @{ kind = "ezsp"; ver = 0; stack = "?" }
      }
    }
    foreach ($t in "`r`n", "version`r`n") {
      $x = [Text.Encoding]::ASCII.GetBytes($t); $st.Write($x, 0, $x.Length); $st.Flush()
      $s = [Text.Encoding]::ASCII.GetString((Read-For $st 1500 { param($b) $false }))
      if ($s -match "Bootloader") { return @{ kind = "bootloader" } }
      if ($s -match "(?i)stack ver|router|unknown command") { return @{ kind = "router" } }
    }
    return @{ kind = "none" }
  } catch { return @{ kind = "closed" } } finally { $c.Close() }
}

# ---- the panel
& $ADB connect $dev | Out-Null
if ((& $ADB -s $dev get-state 2>$null) -ne "device") { Say "Cannot reach $dev over adb." "Red"; exit 1 }
$i = Info
if (-not $i) { Say "AJ Panel does not answer on $($panel):8766." "Red"; exit 1 }
Say "Panel     $(A 'getprop ro.product.model')  AJ Panel $($i.version)  music server $($i.server)"
Say "Bridge    $($i.zigbee_bridge)  | serial $($i.zigbee_serial) | from radio $($i.zigbee_rx) B, to radio $($i.zigbee_tx) B"
if ("$($i.zigbee_bridge)" -like "connected to*") { Say "Something uses the radio now. Stop the Zigbee2MQTT add-on (and ZHA for this panel) and run this again. Nothing changed." "Yellow"; exit 1 }
if ((A "pm list packages $GW") -match $GW -and -not ((A "pm list packages -d $GW") -match $GW)) {
  Say "The Judian Zigbee app still holds the radio. Run first: zigbee_test.bat -panel $panel -on   (makes a backup), then this again. Nothing changed." "Yellow"; exit 1 }
$last = (& $ADB -s $dev logcat -d -s AJPanel 2>$null | Select-String "zigbee bridge: (refused|session ended)" | Select-Object -Last 3) -join "`n"
if ($last) { Say "Last tries seen by the panel:`n$last" "DarkGray" }

# ---- which flow control does the radio answer to?
$ok = $null; $flow = ""
foreach ($f in "none", "rtscts") {
  Say "Asking the radio, flow control '$f' ..."
  Cfg "--ez zigbee_bridge true --es zigbee_allow any --ei zigbee_baud 115200 --es zigbee_flow $f"; Start-Sleep 7
  $a = Ask
  Say "  -> $($a.kind) $(if ($a.kind -eq 'ezsp') { "EZSP v$($a.ver), stack $($a.stack)" })"
  if ($a.kind -ne "none" -and $a.kind -ne "closed") { $ok = $a; $flow = $f; break }
}
$allow = if ($ha) { $ha } else { "ha" }
if (-not $flow) { $flow = "none" }
Cfg "--es zigbee_flow $flow --es zigbee_allow $allow"; Start-Sleep 5
$i = Info; Say "Bridge    $($i.zigbee_bridge)  | serial $($i.zigbee_serial)"
$who = if ($ha) { $ha } else { "$($i.server)" }

if ($ok -and $ok.kind -eq "ezsp" -and $ok.ver -ge 13) {
  Say "`nREADY for Zigbee2MQTT (EZSP v$($ok.ver), $($ok.stack)). Put this in the add-on, section 'serial':" "Green"
  Say "    port: tcp://$($panel):6638`n    adapter: ember`n    baudrate: 115200`n    rtscts: false" "Green"
  Say "Only $who may connect. If your Zigbee2MQTT / Home Assistant has another address, run again with  -ha <its address>" "Yellow"
} elseif ($ok -and $ok.kind -eq "ezsp") {
  Say "`nThe radio works but has the old firmware (EZSP v$($ok.ver), $($ok.stack)); Zigbee2MQTT needs v13. Use ZHA, or flash it first - send me the log." "Yellow"
} elseif ($ok -and $ok.kind -eq "bootloader") {
  Say "`nThe radio is waiting in its bootloader: the last flash did not finish. Not broken - flash again:" "Yellow"
  Say "    zigbee_fw.bat -panel $panel -flash zigbee_firmware\ncp-uart-hw-7.5.2-115200-sw-sengled-e39-g8c.gbl -fromboot -newflow none" "Yellow"
} elseif ($ok -and $ok.kind -eq "router") {
  Say "`nThe radio has the ROUTER firmware, so it cannot be a coordinator. Back to coordinator:" "Yellow"
  Say "    zigbee_fw.bat -panel $panel -flash zigbee_firmware\ncp-uart-hw-7.5.2-115200-sw-sengled-e39-g8c.gbl -fromrouter -newflow none" "Yellow"
} else { Say "`nThe radio does not answer at all. Switch the panel off for 15 s, on again, wait 1 min and run this once more. Still nothing: send me the log." "Red" }
Say "Log: $log"
