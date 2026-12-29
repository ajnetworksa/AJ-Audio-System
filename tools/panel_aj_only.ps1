# panel_aj_only.ps1 - make a panel look like OUR panel: AJ Panel = home screen, vendor apps gone, Android's swipe-down closed.
#   panel_aj_only.bat -panels 192.168.8.208            READ ONLY: shows what is on the panel and what would change
#   panel_aj_only.bat -panels 192.168.8.208 -apply     does it (asks once), then restarts the panel and checks the result
#   panel_aj_only.bat -panels 192.168.8.208 -off       back: vendor apps + vendor home screen + Android swipe-down
# Steps of -apply: 1 newest AJ Panel (0.19.0+)  2 stage 1 + stage 2 of panel_debloat  3 device owner (or the panel's own adb)
#                  4 AJ-only mode  5 restart + check.
# No root; system apps stay in the firmware (-off puts them back). Log: tools\aj_only\<ip>.txt
param([string]$panels = "", [switch]$apply, [switch]$off, [string]$apk = "")
[Console]::OutputEncoding = [Text.Encoding]::UTF8
$ADB = Join-Path $env:LOCALAPPDATA "Android\Sdk\platform-tools\adb.exe"
if (-not (Test-Path $ADB)) { $ADB = "adb" }
$PKG = "com.ajnetwork.ajpanel"; $repo = "ajnetworksa/AJ-Audio-System"; $NEED = [version]"0.19.0"
if (-not $panels) { Write-Host "Give -panels <ip>" -ForegroundColor Yellow; exit 1 }
$dir = Join-Path $PSScriptRoot "aj_only"; New-Item -ItemType Directory -Force $dir | Out-Null

function Say([string]$t, [string]$c = "Gray") { Write-Host "  $t" -ForegroundColor $c; "  $t" | Out-File -Append $script:log -Encoding utf8 }
function Sh([string]$cmd) { (& $ADB -s $script:dev shell $cmd 2>&1 | Out-String).Trim() }
function Cast([string]$action, [string]$extra = "") { Sh "am broadcast -f 32 -n $PKG/.BootReceiver -a $PKG.$action $extra" | Out-Null }
function HomeApp { ((Sh "cmd package resolve-activity --brief -c android.intent.category.HOME -a android.intent.action.MAIN") -split "`n")[-1].Split("/")[0].Trim() }
function PanelVer { $m = [regex]::Match((Sh "dumpsys package $PKG"), "versionName=([0-9.]+)"); if ($m.Success) { [version]$m.Groups[1].Value } else { $null } }
function Owner { (Sh "dumpsys device_policy") -match "(?s)Device Owner:.{0,200}$([regex]::Escape($PKG))" }
function Accounts { @([regex]::Matches((Sh "dumpsys account"), "Account \{name=[^,]*, type=([^}]+)\}") | ForEach-Object { $_.Groups[1].Value } | Sort-Object -Unique) }
function Icons { @((Sh "cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER") -split "`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ -match "^[A-Za-z0-9_.]+/" } | ForEach-Object { $_.Split("/")[0] } | Sort-Object -Unique) }
function Info { try { Invoke-RestMethod "http://$($script:ip):8766/api/info" -TimeoutSec 4 } catch { $null } }
function Report {
  Say "model      $(Sh 'getprop ro.product.model')  Android $(Sh 'getprop ro.build.version.release')"
  Say "AJ Panel   $(PanelVer)"
  Say "home       $(HomeApp)"
  Say "owner      $(if (Owner) { 'AJ Panel is device owner' } else { 'no' })   accounts: $((Accounts) -join ', ')"
  Say "app icons  $((Icons) -join ', ')"
  $i = Info; if ($i) { Say "AJ-only    $($i.aj_only) $($i.aj_only_state)   updates: $($i.silent_via)" } else { Say "AJ Panel does not answer on port 8766" "Yellow" }
}

foreach ($ip in $panels.Split(",")) {
  $ip = $ip.Trim(); if (-not $ip) { continue }
  $dev = "$($ip):5555"; $log = Join-Path $dir "$ip.txt"
  Write-Host "`n=== $ip ==="
  "`n==== $ip $(Get-Date -Format s) apply=$apply off=$off" | Out-File -Append $log -Encoding utf8
  & $ADB connect $dev | Out-Null
  if ((& $ADB -s $dev get-state 2>$null) -ne "device") { Say "not reachable over adb (panel on? adb allowed on its screen?)" "Red"; continue }
  Report

  if ($off) {
    Cast "AJ_ONLY" "--ez on false"; Start-Sleep 4
    & (Join-Path $PSScriptRoot "panel_debloat.ps1") -panels $ip -restore
    Cast "HOME_ON" "--ez on false"; Start-Sleep 1
    Say "after:"; Report
    Say "Press Home on the panel and choose the vendor screen if Android asks." "Cyan"
    continue
  }
  if (-not $apply) {
    & (Join-Path $PSScriptRoot "panel_debloat.ps1") -panels $ip
    & (Join-Path $PSScriptRoot "panel_debloat.ps1") -panels $ip -stage 2
    Say "READ ONLY - nothing changed. Run again with -apply." "Cyan"; continue
  }

  Write-Host "  This removes the apps listed by panel_debloat (stage 1 + 2: vendor home screen, music, smart-home), and makes" -ForegroundColor Yellow
  Write-Host "  AJ Panel the fixed home screen. Knob / side keys handled by the vendor home screen may stop. Undo: -off" -ForegroundColor Yellow
  if ((Read-Host "  Type YES to go on") -cne "YES") { Say "stopped, nothing changed"; continue }

  # 1 - AJ Panel new enough?
  $v = PanelVer
  if (-not $v -or $v -lt $NEED) {
    $file = $apk
    if (-not $file) {
      try {
        [Net.ServicePointManager]::SecurityProtocol = [Net.SecurityProtocolType]::Tls12
        $rel = Invoke-RestMethod "https://api.github.com/repos/$repo/releases/latest" -Headers @{ "User-Agent" = "aj-deploy" } -TimeoutSec 20
        $as = $rel.assets | Where-Object { $_.name -match '^AJ_Panel_v([0-9.]+)\.apk$' } | Select-Object -First 1
        if ($as -and [version]($as.name -replace '^AJ_Panel_v|\.apk$', '') -ge $NEED) {
          $file = Join-Path $dir $as.name; Say "downloading $($as.name)"
          Invoke-WebRequest $as.browser_download_url -OutFile $file -UseBasicParsing -TimeoutSec 300
        }
      } catch { Say "GitHub: $($_.Exception.Message)" "Yellow" }
    }
    if (-not $file -or -not (Test-Path $file)) { Say "AJ Panel $NEED is not released on GitHub yet: push aj-audio, wait for the green build, run this again. Nothing changed." "Red"; continue }
    & $ADB -s $dev push $file /data/local/tmp/ajpanel.apk | Out-Null
    Say "install: $(Sh 'pm install -r -g /data/local/tmp/ajpanel.apk')"
    Sh "rm /data/local/tmp/ajpanel.apk" | Out-Null
    $v = PanelVer
    if (-not $v -or $v -lt $NEED) { Say "AJ Panel was not updated - stopped, no app removed" "Red"; continue }
  }
  Sh "appops set $PKG SYSTEM_ALERT_WINDOW allow; appops set $PKG REQUEST_INSTALL_PACKAGES allow; appops set $PKG WRITE_SETTINGS allow" | Out-Null

  # 2 - AJ Panel becomes home, vendor apps go
  & (Join-Path $PSScriptRoot "panel_debloat.ps1") -panels $ip -apply
  & (Join-Path $PSScriptRoot "panel_debloat.ps1") -panels $ip -apply -stage 2
  if ((HomeApp) -ne $PKG) { Say "AJ Panel is not the home screen yet - stopped before locking anything. Log: $log" "Red"; Report; continue }

  # 3 - device owner: refused while the panel has accounts (Judian's went with jdmediarender; a Google account must be signed out)
  if (-not (Owner)) {
    Start-Sleep 3
    $r = Sh "dpm set-device-owner $PKG/.AdminReceiver"
    Say "device owner: $(($r -split "`n")[0].Trim())"
    if (-not (Owner)) {
      $acc = Accounts
      if ($acc) { Say "accounts in the way: $($acc -join ', ')" "Yellow" }
      $i = Info
      if (-not $i -or $i.silent_via -ne "local adb") {
        Say "using the panel's own adb instead: ON THE PANEL tick 'Always allow' and tap Allow (60 s) ..." "Yellow"
        Cast "ADB_PAIR"
        foreach ($k in 1..30) { Start-Sleep 2; $i = Info; if ($i -and $i.adb_pair -match "allowed|unexpected") { break } }
      }
    }
  }

  # 4 - AJ-only mode, 5 - restart and look again
  Cast "AJ_ONLY" "--ez on true"; Start-Sleep 5
  $i = Info; if ($i) { Say "AJ-only: $($i.aj_only_state)" }
  Say "restarting the panel ..."
  & $ADB -s $dev reboot | Out-Null
  Start-Sleep 25
  $up = $false
  foreach ($k in 1..40) {
    & $ADB connect $dev | Out-Null
    if ((& $ADB -s $dev get-state 2>$null) -eq "device" -and (Sh "getprop sys.boot_completed") -eq "1") { $up = $true; break }
    Start-Sleep 4
  }
  if (-not $up) { Say "the panel is not back on adb after 3 min - look at its screen (network adb may be off after a restart)" "Red"; continue }
  Start-Sleep 20
  Say "after the restart:"; Report
  $i = Info
  $okHome = (HomeApp) -eq $PKG; $okSwipe = $i -and $i.aj_only -and "$($i.aj_only_state)" -match "^on .{1,4} (device owner|local adb)$"
  if ($okHome -and $okSwipe) { Say "DONE - AJ Panel is home and Android's swipe-down is closed. Try: swipe down, Home, Back, side keys, volume knob, sound." "Green" }
  else { Say "NOT COMPLETE - home ok: $okHome, swipe-down closed: $okSwipe. The log has everything: $log" "Yellow" }
}
