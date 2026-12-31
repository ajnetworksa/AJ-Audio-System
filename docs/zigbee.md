# zigbee.md — using the panels' built-in Zigbee radio with Home Assistant (instead of Smart Life)

Status: ZHA test on the X8 through the AJ Panel bridge (D-022). Radio firmware change tried on S10A_EN (D-029): radio silent afterwards – cause found 2026-12-15: module is a TYZS13 (EFR32MG13P) and the image was for MG1B; repaired over SWD 2026-12-16 (EmberZNet 6.7.8 MG13) – other panels: check the module marking first (TYZS13 = MG13).

## What we know about our panels
- **Judian P8** (and likely X8/M20): Tuya Zigbee gateway inside, module on **/dev/ttyS3** (`tuya-kdql3oqd1xupvuxq`), Android 10, no root via adb, SELinux permissive, a root `sshd` on :22 (key-only, key unknown).
- **DSPPA DM938T**: Tuya Smart app `com.yjy.tuyaiot` (v17); whether it has its own Zigbee radio is unknown → probe.
- Unknown: which chip is in the module (Silicon Labs EFR32 = can become a standard EZSP coordinator; Telink/other = no), who owns /dev/ttyS3, its rights, and whether the Tuya gateway app offers local LAN control.

## The three ways (from easiest to most "pure")

| | How | Smart Life keeps working | Needs | Local (no internet) |
|---|---|---|---|---|
| **A. Cloud** | HA's official **Tuya** integration (log in by scanning a QR code with the Smart Life app). All Zigbee devices paired to the panels appear in HA. | yes | nothing on the panels | no – via Tuya cloud, ~0.5–2 s |
| **B. Local, keep Tuya** | **LocalTuya / Tuya Local** (HACS) talk to the panel's gateway on the LAN with each device's *local key* + sub-device id (cid). | yes | the gateway app must answer on the LAN (port 6668); local keys from a free Tuya IoT developer account | yes |
| **C. Replace Tuya** | Use the radio as a normal **Zigbee coordinator** for **ZHA / Zigbee2MQTT**: (1) flash standard EZSP firmware on the module, (2) a small AJ app passes /dev/ttyS3 to HA over TCP (`socket://panel-ip:6638`), (3) Tuya gateway app disabled with `pm disable-user` (no root). | **no** – Smart Life loses that gateway | EFR32 chip; /dev/ttyS3 readable/writable by an app; firmware flash (on the Moes T6E this needed opening the panel and soldering 4 wires) | yes, fastest |

Precedent for C: the Tuya **Moes T6E** Android panel (Rockchip PX30, Tuya TYZS13 = Silicon Labs EFR32MG13P) runs Zigbee2MQTT after reflashing the module to EZSP 6.9.1 over its serial pads (Elelabs flasher, CH340 adapter) — but that guide used `su` (root) to open the serial port and hide the Tuya launcher. Our rule is **no root**, so C only works if /dev/ttyS3 is accessible to apps (probe shows it) or the owner decides otherwise.

## Probe (read-only)
`tools\zigbee_probe.bat` (optional `-panels "ip1,ip2"`) → `tools\logs30\<ip>.txt`: serial ports with owner/rights/SELinux label, which process holds them (and its user id), the sysfs/USB path of the radio, Tuya/gateway apps and processes, listening ports (6668 = Tuya LAN), Zigbee lines in the Android log.

## Probe 1 results (logs30)
| | Judian X8 (.165) | Judian P8 (.194) | DSPPA DM938T (.46) |
|---|---|---|---|
| Zigbee radio | yes, `/dev/ttyS3` (`persist.sys.jd.zbg.tty`), module `tuya-kdql3oqd1xupvuxq` | same | **none found** – Tuya app `com.yjy.tuyaiot` is only the panel itself as a Wi-Fi Tuya device |
| Port rights | `crw-rw-rw-` **world read/write** → any app can open it, **no root needed** | same | – |
| Gateway app | `com.judian.gateway.c6` (JdZigbee, /vendor/app) with Tuya's **`tuya_z3.c`** host stack = Zigbee 3.0 stack runs on Android, module is a network co-processor (Silicon Labs EZSP style) | same, but `GatewayActive=false` (not added to Smart Life) | – |
| Tuya LAN port **6668** | **open** (LAN protocol 3.4) – has Zigbee sub-devices (e.g. cid `60b763fffe140c8f`) | closed (gateway not activated) | closed |
| Note | | the Judian app also reports our song title to Tuya as a data point | |

**Meaning:** for the Judian panels both B (LocalTuya through port 6668, keep Smart Life) and C (own coordinator, no root because ttyS3 is world-writable) look possible. DSPPA has no Zigbee radio. Next: `tools\zigbee_probe2.bat` reads the serial settings and copies the JdZigbee app (to identify radio firmware / protocol / speed); `-restart` reboots the panel once to capture the gateway's start-up log.

## Probe 2 results (logs31, X8 .165)
- **Serial line:** `/dev/ttyS3` 115200 baud, 8N1, **RTS/CTS hardware flow control** (`crtscts`), raw.
- **Protocol (from `libtuya_android.so` strings):** Silicon Labs **EmberZNet `Z3GatewayHost`** built into Tuya's SDK (`zigbee_host/slabs/v2.2`) → talks **EZSP over ASH** to the module ("ASH connected", "ERROR: NCP EZSP protocol version of 0x%x does not match Host version", options `-f r` = RTS/CTS, `-r` NCP reset by RST frame). So the module is a standard **Silicon Labs EZSP NCP** (EFR32 family) – the same kind of radio ZHA (`bellows`, radio type EZSP) and Zigbee2MQTT (`adapter: ember`) use.
- **Module firmware:** Tuya updates it over the cloud (`/tmp/ota-files/NcpUpgrade.ota`, `/tuya/NcpUpgrade_backup.ota`); the APK carries no firmware file. The **EZSP version is still unknown** – it decides ZHA (works with old EZSP) vs Zigbee2MQTT `ember` (needs EZSP v13+ / EmberZNet 7.4+).
- **Start-up log (`-restart`, logs31\192.168.8.165\startup_logcat.txt):** `ezsp ver: 0x7  stack ver 6.5.0` (EmberZNet 6.5.0, EZSP protocol **v7**), NCP manufacturer 0x0002, Tuya NCP version 0x1005 (`ncp_ver65_1_0_5`), "ncp start success". SELinux on the panel is **permissive** (denials only logged). Two sub-devices are paired (`60b763fffe140c8f`, `a4c1382484fa31c1`); the gateway is live on Tuya EU cloud.
- **What EZSP v7 means:** ZHA (`bellows`) supports EZSP v4 and newer → **ZHA can use this radio as it is**. Zigbee2MQTT's `ember` driver needs EZSP v13+ and its old `ezsp` driver needs v8+ → **Zigbee2MQTT would need new radio firmware** (reflash, risky on a soldered module – not planned).

**Meaning:** option **C** is technically realistic without root and without reflashing: an AJ "Zigbee bridge" in the panel app opens ttyS3 (115200, RTS/CTS) and forwards the bytes to TCP (e.g. port 6638); HA ZHA connects to `socket://192.168.8.165:6638`, radio type EZSP. Costs: the Judian/Tuya gateway app must be switched off (`pm disable-user com.judian.gateway.c6`, undo with `pm enable`), and **every Zigbee device must be re-paired** to the new HA network (they leave Smart Life). Open checks: whether bellows accepts Tuya's NCP build (first test on the X8 with the gateway app disabled), and whether the TCP bridge keeps ASH timing reliable.

## Decision after the probe
- Port 6668 open → try **B** first (keeps Smart Life, local).
- ttyS3 world-accessible or group our app can use + EFR32 found → **C** possible without root (one panel first, after a backup).
- Otherwise **A** works today; C would need root or opening the panel – owner's decision.

## Test build (AJ Panel 0.7.1, X8 only)
AJ Panel has a **Zigbee bridge** (off by default): `/dev/ttyS3` (115200 8N1, RTS/CTS) ↔ TCP port **6638**, one client, only from the music server's address (= HA) unless set to `any`. State in `/api/info` (`zigbee_bridge`, `zigbee_rx`, `zigbee_tx`).

`tools\zigbee_test.bat` (panel `-panel 192.168.8.165` by default):
1. **No switch = backup only, changes nothing.** → `tools\zigbee_backup\<ip>_<date>\`: `.jd-tuya` folder (Tuya Zigbee host files: device list, flags, radio-firmware backups), gateway package info, disabled-app list, getprop, settings, ttyS3 settings, and (if the panel allows it – tap "Back up my data" on the panel) the gateway app's data.
2. **`-on`**: backup again → force-stop + `pm disable-user` the Judian gateway → bridge on → **radio network backup** with zigpy-cli (`zigbee_network.json`: PAN, channel, network key, frame counter – lets us put the Tuya network back) → bridge locked to HA again. Needs Python 3 on the PC (zigpy-cli is installed once into `tools\.zigpy-venv`). If that backup fails the script stops before the HA steps: install Python 3 (python.org, tick "Add to PATH" – the Windows Store "python" stub doesn't count) and run **`-netbackup`**, which repeats only the radio-network backup.
3. In HA: Add integration → **Zigbee Home Automation** → enter manually → **EZSP** → `socket://192.168.8.165:6638`, 115200.
4. **`-off`** (undo): optionally restores `zigbee_network.json` into the radio (needed if ZHA formed its own network), bridge off, `pm enable` the gateway, reboot. Remove/disable ZHA in HA first.
5. **`-status`**: bridge state and byte counters.

`zigbee_backup\` and `.zigpy-venv\` are git-ignored – `zigbee_network.json` contains the Zigbee network key.

## Radio firmware change for Zigbee2MQTT (D-029, 2026-11-24) – TEST on S10A_EN (192.168.8.60) only – spare panel
**Why:** Zigbee2MQTT's `ember` driver needs **EZSP v13+ (EmberZNet 7.4+)**; its old `ezsp` driver is deprecated. Our radios run
**EZSP v7 / EmberZNet 6.5.0 build 188** (Tuya NCP 1.0.5) – fine for ZHA, not for Zigbee2MQTT. New radio firmware fixes that,
and Zigbee2MQTT then talks to the panel over the same bridge: `tcp://<panel>:6638`.

**Not known yet (the probe finds out):** the exact chip (EFR32MG1B? MG13? MG21? – decides which firmware), whether the radio has
a **serial bootloader** (`bootloader version` ≠ 0xFFFF), and its pins. No Tuya radio-firmware file is stored on the panel
(`.jd-tuya` only has `ncp_ver65_1_0_5_flag`; Tuya downloads the image from its cloud only when updating).

### S10A_EN probe (2026-11-26, `zigbee_fw.bat`, read only)
EZSP **v7**, EmberZNet **6.5.0.0 build 188** (same Tuya NCP as the X8), no board/manufacturer strings, radio IEEE
`c4:d8:c8:ff:fe:51:86:2b`, **Gecko bootloader present, version 0x0108 (1.8)** → serial reflash possible. platform/micro/phy
4 / 24 / 15 = Cortex-M / `EMBER_MICRO_CORTEXM3_EFR32` (Silicon Labs EFR32; the id does not tell MG1B vs MG13 vs MG21 → module
photo). Network backup OK (`192.168.8.60_fw_20261126_105029\zigbee_network.json`). No Tuya firmware file on the panel.
Note: a 2019-era bootloader (1.8) may need a bootloader update before EmberZNet 7.4+ images run – check per image.

**Which chip, without opening the panel (2026-11-26):** the software cannot name the exact part (micro 24 = any EFR32,
phy 15 = RAIL). Evidence:
- EmberZNet **6.5.0.0** cannot be Series 2 – EFR32xG21 support came in 6.5.3 → Series 1 (MG1B / MG12 / MG13).
- The stock radio of the **Lidl Silvercrest / Tuya TYGWZ01 gateway** reports exactly the same `6.5.0.0 build 188`, EZSP v7,
  RTS/CTS – its module is the **Tuya TYZS4 = EFR32MG1B232F256GM48**, UART TX PA0, RX PA1, RTS PA4, CTS PA5, 115200.
  Lidl owners flash a new NCP over the **stock Tuya bootloader** through a serial→TCP bridge, exactly our method.
- → most likely the same TYZS4 module (not proven). Candidate image: jnilo1/hacking-lidl-silvercrest-gateway (MIT)
  `2-Zigbee-Radio-Silabs-EFR32/24-NCP-UART-HW/firmware/ncp-uart-hw-7.5.2-115200-hw.gbl` – EmberZNet 7.5.2, EZSP v13,
  115200, hardware flow control, built for EFR32MG1B232F256GM48 (sha256 c6996c6c…0f703cce, repo commit 695628a).
- Ways to confirm without tools: Judian's spec sheet / ask Judian or the seller "which Zigbee module (TYZS4?)", a teardown
  photo of the same model, a label visible through a vent.

### Backup plan – four levels of "going back"
| Level | What it saves | How | Status |
|---|---|---|---|
| 1. Network | PAN, channel, network key, frame counter → paired devices stay on the network with ANY EmberZNet firmware | `zigbee_network.json` (zigpy); `zigbee_fw.bat` makes a fresh one before every write; `-restorenet` writes it back. Also HA → ZHA → Download backup | ✅ one from 2026-11-17 (`192.168.8.165_20261117_121838`) |
| 2. Serial bootloader | flashing a `.gbl` never overwrites the bootloader; a wrong/failed image leaves the radio **in the bootloader** → flash another `.gbl` | `zigbee_fw.bat -flash` / `-revert` | probe shows if present |
| 3. Back to Tuya / Smart Life | the Judian gateway only accepts **EZSP v7** (it checks the protocol version) | Tuya's own image if the probe finds one on the panel (`tuya_fw\`), otherwise a full SWD dump (level 4); a generic EmberZNet 6.x image works with ZHA but may not satisfy the Tuya app | ⚠️ no Tuya image yet |
| 4. Full flash image | exact original incl. bootloader and tokens; the **only rescue** if a new firmware starts but cannot talk (wrong UART/RTS/CTS pins) | panel opened, SWD debugger (J-Link or ST-Link V2 clone) on SWDIO/SWCLK/GND/3V3, `commander readmem … --outfile original.bin` (Simplicity Commander) or OpenOCD; restore `commander flash original.bin` | optional, strongly recommended before the first flash |

**Main brick risk:** on these Tuya modules the bootloader can only be entered by a command from the running firmware
(EZSP `launchStandaloneBootloader`) or when the application slot is empty – a reset goes straight to the application and there
is no bootloader pin/button (Lidl/TYZS4 post-mortem). So an image that starts but does not answer on the UART (wrong pins,
wrong flow control, **or the wrong chip** – it crash-loops) leaves the radio unreachable → only SWD helps (cover off). The
panel itself (screen, music, dashboard) keeps working; only its Zigbee radio is lost. Hence: S10A only, image built for this
module, and `-flash` only after the owner accepts that risk.

### Result on S10A_EN (2026-11-26): radio silent after the flash – needs SWD
- `-flash ncp-uart-hw-7.5.2-115200-hw.gbl`: EZSP 6.5.0 detected, bootloader entered, **upload 208 kB / 208 kB accepted**.
- Afterwards: no answer at all – `-identify` (EZSP 115200/230400/460800, Gecko bootloader, CPC, Spinel, router; with and
  without RTS/CTS) got **0 bytes from the radio**, also after a 10–15 s power cut. Not in the bootloader either → the new
  application starts but does not talk on these UART/flow pins, or does not run on this chip / with this old bootloader (1.8).
- The panel itself works normally; only its Zigbee radio is out until it is opened (SWD, below).
- **Rule now: do not flash any other panel** until the S10A is opened and read over SWD (exact chip from its DEVINFO, the
  image that is on it, real UART/RTS/CTS routing). The S10A then becomes the reference that makes the others safe.
- X8 / P8 untouched (Tuya firmware, ZHA still possible on one of them).

### S10A opened (2026-12-15): the module is a TYZS13, not a TYZS4 – this is why the radio went silent
- Photo of the S10A board: green module marked **TYZS13**, 38.4 MHz crystal, u.FL antenna. Tuya datasheet: TYZS13 =
  **EFR32MG13P732F512GM48** (Series 1 **MG13**, 512 KB flash, 64 KB RAM, 15 × 18 mm, three rows of pads at 1.27 mm).
- We flashed `ncp-uart-hw-7.5.2-115200-hw.gbl`, built for **EFR32MG1B232F256GM48** (TYZS4). The old bootloader (1.8) accepted
  it, but that code cannot run on an MG13 → crash loop, 0 bytes on the UART. The chip itself is fine.
- TYZS13 pads (Tuya datasheet): 1 GND · 15 nRST · **18 SWCLK** · **19 SWDIO** · 24 SWO (PF2) · 28 GND · 29/30 3.3 V; UART TX PA0,
  RX PA1, RTS PA2 (pad PWM2), CTS PF4 (pad PWM3); gateway = 115200 with RTS/CTS.
- Layout (datasheet top view, antenna top-left): pads 1–11 left side top→bottom, **12–19 bottom row left→right**
  (12 ADC, 13 PB15, 14 PB13, 15 nRST, 16 TX, 17 RX, **18 SWCLK, 19 SWDIO** = the two right-most bottom pads), 20–30 right side
  bottom→top (30 3V3 top, 29 3V3, 28 GND, 27 PWM1, 26 PWM2/RTS, 25 PWM3/CTS, 24 SWO …). On the S10A board the panel uses
  15/16/17 (bottom), 30/29/28 and 26/25 (right) – matches the photo. SWD pads 18/19 are free.
- ST-Link V2 clone (10-pin label): 2 SWCLK → pad 18, 4 SWDIO → pad 19, 6 GND → pad 28; its 3.3 V pin stays unconnected
  (the panel powers the module); RST not needed.
- Recovery plan: (1) SWD read-only `commander device info` (confirms MG13P732F512, lock state) and a full dump
  `readmem --range 0x0:0x80000`; (2) erase only the application area (keep the bootloader at the start of flash) → with an empty
  application slot the stock Gecko bootloader stays active; (3) power on, `zigbee_fw.bat -identify` should find the bootloader;
  (4) flash an **MG13** NCP `.gbl` over the cable as before (`zigbee_fw.bat -flash`); (5) `-restorenet`.
- MG13 NCP images known to work on Tuya TYZS13 panels (Moes T6E): `efr32mg13p-v8-6910-115200.gbl` (EmberZNet 6.9.1, EZSP v8,
  zha-ng/EZSP-Firmware, Elelabs ELU013) – ZHA OK; community note: 6.7.8 / 6.10.x are more stable. Zigbee2MQTT `ember` needs
  EmberZNet 7.4+ → an MG13P732 7.x build still has to be found or built. **Never flash an MG1B image on these panels.**

### S10A SWD result (2026-12-16, `tools\zigbee_swd.bat`, ST-Link V2, read only)
- Connected at 200 kHz, 3.24 V: **EFR32MG13P Mighty Gecko rev 46, 512 KiB, 2 KiB pages**, lock bits all FF = **not locked**;
  EUI64 c4:d8:c8:ff:fe:51:86:2b (same as the probe). Chip in lockup ("double fault") = crash loop.
- Backup `tools\zigbee_backup\swd_s10a_20261216_091143\` (main flash, bootloader area, user data, lock bits).
- Layout found: Gecko bootloader in the **separate bootloader area 0x0FE10000** (intact). Main flash: old Tuya vector table at
  0x0000 (reset → 0xCC89) + the Lidl/MG1B NCP image written at **0x4000–0x37000** (its strings at 0x34564), tokens at
  0x7D000–0x7E800. MG13 applications start at 0x0000, MG1B ones at 0x4000 → the bootloader jumps into a half-overwritten Tuya
  application → crash. Fix: erase 0x0–0x37000 (`zigbee_swd.bat -erase`), bootloader stays awake, flash an MG13 `.gbl`.
- MG13 images in `tools\zigbee_firmware\` (zha-ng/EZSP-Firmware, Elelabs-ELU013 = same EFR32MG13P732F512GM48, commit fceff1f):
  `efr32mg13p-v8-6780-sw-115200.gbl` (EmberZNet 6.7.8, EZSP v8, **software flow control**, sha256 afb4b334…) – first choice;
  `efr32mg13p-v8-6910-115200.gbl` (6.9.1, hardware flow; ELU013's RTS/CTS pins may differ from TYZS13's PA2/PF4).

### S10A radio repaired (2026-12-16)
- `zigbee_swd.bat -erase`: 0x0–0x37000 erased (verified FF), bootloader + tokens kept → Gecko Bootloader **1.8.0** answered at
  115200 **without** flow control (with RTS/CTS: 0 bytes).
- `zigbee_fw.bat -panel 192.168.8.156 -flash zigbee_firmware\efr32mg13p-v8-6780-sw-115200.gbl -fromboot -newflow none`:
  first try stopped at 51 % (XMODEM "3 consecutive failures" – Wi-Fi/bridge hiccup; bootloader stayed active, no restart),
  second try OK. Now: **EZSP v8, EmberZNet 6.7.8.0 build 373**, same IEEE c4:d8:c8:ff:fe:51:86:2b, bootloader present
  → future firmware goes over the cable again (no probes). Bridge setting: 115200, flow `none` (software flow control).
- S10A's address is now **192.168.8.156** (DHCP; was .60).
- Next: Zigbee2MQTT `ember` needs EmberZNet 7.4.x (EZSP v13) – last line that supports Series 1 – to be built for
  EFR32MG13P732F512GM48 (UART PA0/PA1, RTS PA2, CTS PF4, or software flow). Until then ZHA, or Z2M's deprecated `ezsp`.
- **EmberZNet 7.5.2 for Z2M `ember`:** the Lidl project (jnilo1/hacking-lidl-silvercrest-gateway, MIT, commit b02ce07) ships a
  hardware-validated NCP for the Sengled G4 = **EFR32MG13P732F512IM32** (same MG13P732 die, 32-pin package), USART0 **PA0 TX /
  PA1 RX = TYZS13**, software XON/XOFF flow, 115200: `ncp-uart-hw-7.5.2-115200-sw-sengled-e39-g8c.gbl` (sha256 bf87e093…,
  LZ4 PROG at 0x0 like the 6.7.8 image our bootloader 1.8 already accepted). Flash from the running 6.7.8:
  `zigbee_fw.bat -panel 192.168.8.156 -flow none -flash zigbee_firmware\ncp-uart-hw-7.5.2-115200-sw-sengled-e39-g8c.gbl -newflow none`.
  Risk: 48-pin vs 32-pin build (DC-DC/pin defaults) – if it does not answer, back to 6.7.8 over SWD erase + -fromboot.
- **Result 2026-12-16:** ZHA tested OK on 6.7.8 first (EZSP, `socket://192.168.8.156:6638`, 115200, flow `software`); then
  7.5.2 flashed in one go (214 kB, 44 s) → **EZSP v13, EmberZNet 7.5.2.0**, IEEE unchanged, bootloader kept. Ready for
  Zigbee2MQTT: `serial: {port: tcp://192.168.8.156:6638, adapter: ember, baudrate: 115200, rtscts: false}`.

### Zigbee2MQTT on a panel radio – one command (2026-12-29)
`tools\zigbee_z2m.bat -panel <ip> [-ha <address of Zigbee2MQTT>]` (stop the add-on first): asks the radio itself (ASH reset + EZSP version, no Python,
writes nothing into the radio), finds the right flow control, sets the bridge (on, 115200, flow, allowed address) and prints the `serial:` lines.
Also says when the radio sits in its bootloader (flash not finished), has router firmware, or has the old EZSP v7. `Failed to start EZSP layer
with status=HOST_FATAL_ERROR` = the port is reachable but the radio gave no valid answer: wrong flow control (7.5.2 "sw" image = `none`), bridge
allows another address only, or radio in the bootloader.

### Pairing mode from the panel (AJ Panel 0.21.0, INTEGRATION C19)
Settings → Zigbee radio (installer PIN) → **Pair a new device**: turns on the "Permit join" switch of the Zigbee2MQTT that uses this panel's radio
(254 s, countdown, Stop, new devices are listed). One Zigbee2MQTT = automatic; several = the installer picks once, or AJ Netweb Zigbee tells it.
"Leave network" / "Search" are shown only with router firmware – a coordinator has its own network and joins nobody.

### Router or coordinator – from the panel / Installer (AJ Panel 0.17.1)
- **S10A test 2026-12-16:** Z3 router firmware (Sengled G4 build, `z3-router-7.5.2-115200-sw`) runs on the TYZS13: `version` → `stack ver. [7.5.2.0]`.
- A radio with the **Z3 router firmware** joins any coordinator that has Permit join open (searches every 10 s while not joined)
  and stays on it after power cuts. To move it: remove it in Zigbee2MQTT (sends "leave"), or **Leave network** in the panel
  (Settings → Zigbee radio, installer PIN) / AJ Installer (Rooms → panel → Zigbee radio) / `zigbee_fw.bat -routercmd "network leave"`;
  then Permit join on the new coordinator only.
- Admin endpoint `GET /api/zigbee[?cmd=version|info|network status|network leave|network steer]` (Bearer = MA admin token) →
  `{bridge, serial, role: off|coordinator|router|waiting, detail, cmd?, answer?}`.

### If the radio is bricked – recovery with the cover open (SWD)
A "bricked" radio is not broken hardware: the chip is fine, it just runs firmware we cannot talk to over the cable. The
chip's debug port (SWD) always works (unless Tuya set the debug lock – then a full chip erase unlocks it).
- **Tools (one of):** Segger J-Link (EDU Mini for home use / BASE for business) + free Simplicity Commander; or a cheap
  **ST-Link V2 clone + OpenOCD** (its `efm32` driver knows EFR32MG1B/MG12/MG13); fine wire or pogo pins, soldering iron.
- **5 wires** to the module/test pads: **SWCLK = PF0, SWDIO = PF1** (all EFR32 Series 1), **GND**, **VTref/3.3 V**
  (only as reference – the panel powers the module; never feed 3.3 V from the programmer into a powered panel), optional RESET.
  Exact pads: module datasheet (TYZS4) or by tracing.
- **Recovery:** (1) read out the flash first if it is readable (`commander readmem --device EFR32MG1B232F256GM48 --range
  0x0:0x40000 --outfile s10a_now.bin`); (2) write a working bootloader + NCP – e.g. the Lidl project's
  `bootloader-uart-xmodem-2.4.2-combined.s37`, then the NCP `.gbl` over the cable as usual (or the NCP directly over SWD);
  (3) if locked: `commander device recover` (J-Link) / mass erase, then step 2. Radio IEEE comes from the chip's factory info.
- **With the cover open anyway, do the full backup first** (`readmem` of the whole flash = exact Tuya original incl. bootloader
  and tokens) – then even Smart Life can be restored byte for byte (`commander flash s10a_original.bin`).
- What cannot be recovered without such a backup: the exact Tuya firmware (Tuya only delivers it from its cloud). The radio can
  always be made a Zigbee2MQTT / ZHA coordinator again.

### Steps (each script says what it changes)
0. S10A_EN first: `zigbee_probe.bat -panels 192.168.8.60` (read only: is there a radio on /dev/ttyS3, which gateway app), then
   `zigbee_test.bat -panel 192.168.8.60` (backup only) and `-panel 192.168.8.60 -on` (gateway off, bridge on, network backup).
   The X8 keeps its Tuya firmware (its 2026-11-17 backup stays as reference). `zigbee_fw.bat` has no default panel: always `-panel <ip>`.
1. HA: disable ZHA for this radio. Run **`zigbee_fw.bat`** (READ ONLY: fresh network backup, radio identity, bootloader yes/no,
   copies any Tuya firmware file) → send `radio_probe.txt` (no secrets in it) + a **photo of the Zigbee module** (its marking,
   e.g. TYZS4 / ZS3L / EFR32MG13P).
2. Firmware choice (after step 1): EmberZNet **7.4 or newer NCP**, UART on the module's pins, RTS/CTS, 115200. Sources by chip:
   MG21 – community builds of the Silicon Labs firmware builder; MG1B – the Lidl Silvercrest gateway project (EmberZNet 7.5.1 on
   EFR32MG1B, flashed over a serial→TCP bridge exactly like ours); MG13 – likely our own build. No image without the chip + pins.
3. Optional/recommended: SWD dump (level 4).
4. **`zigbee_fw.bat -flash <file.gbl>`** (WRITES the radio): probe + backup again, asks to type FLASH, bridge without flow
   control while the bootloader runs (it ignores RTS/CTS), universal-silabs-flasher over `socket://<panel>:6638`, then RTS/CTS
   again and a probe of the new firmware (expect EZSP v13+). `-newbaud/-newflow` if the new image uses other settings.
5. **`zigbee_fw.bat -restorenet`** (keep the old network) – or let Zigbee2MQTT form a new one.
6. Zigbee2MQTT add-on: `serial: {port: "tcp://192.168.8.60:6638", adapter: ember}` (flow control is done by the panel's UART,
   the TCP side has none). Remove the ZHA entry for this radio. The bridge only accepts Home Assistant's address.
7. Way back: `zigbee_fw.bat -revert <EZSP v7 image>` then `zigbee_test.bat -off` (Smart Life), or level 4 (SWD restore).

AJ Panel 0.9.7: bridge speed/flow control are settings (`--ei zigbee_baud`, `--es zigbee_flow rtscts|none`, adb CONFIG);
`/api/info` → `zigbee_serial` ("115200 rtscts"). `none` is only for flashing.

### Several panels in one Home Assistant
- One Zigbee network = one coordinator = **one Zigbee2MQTT instance**. The official add-on runs once; each further panel-coordinator
  needs another instance (a community multi-instance add-on or Docker on another machine) with its own `base_topic`, data
  folder, frontend port and its own PAN / extended PAN / network key (never clone a network). ZHA takes only one coordinator.
- Devices on different networks cannot bind to each other; automations between them go through HA.
- **Recommended for one home:** ONE coordinator (one panel, or a dedicated LAN coordinator) and the other panels' radios as
  **Zigbee routers** (router firmware runs on its own, no bridge/Z2M instance) → one mesh, the panels are the "amplifiers".
  Separate coordinators only per building or above ~150 devices (the survey app's sizing rule).
- A panel whose radio has new firmware is no longer a Tuya/Smart Life gateway.

## Site survey app – AJ Zigbee Survey (D-022, 2026-11-17)
Phone app `apps/zigbee-survey` (com.ajnetwork.ajzigbee, Android 7+): answers "how many coordinators / routers do I need, and does this coordinator cover the area?" and makes a PDF report.
- **Coordinator on the phone (USB-OTG):** one of the owner's HA sticks is plugged into the phone. Auto-detect Silicon Labs **EZSP** (ASH; EZSP v4–v13+; 115200 / 460800 / 230400) or TI **Z-Stack ZNP** (115200, zigpy-znp style RTS reset + 0xEF bootloader skip). USB-serial drivers in the app: CP210x, CH34x, CDC-ACM (CH9102F), FTDI. Shows protocol, firmware, IEEE, board string, USB chip, ZHA / Z2M suitability.
- **Read-only:** EZSP version / getEui64 / getMfgToken / getValue / startScan; ZNP SYS_PING / SYS_VERSION / UTIL_GET_DEVICE_INFO / ZDO_NWK_DISCOVERY_REQ. No network form/init/leave, no NV writes → HA's network on the stick is untouched (that HA network is offline while the stick is in the phone).
- **Measure a spot:** 3 beacon scans on the target network's channel (coordinator + every router in range answer; EZSP gives RSSI, TI gives LQI + sender address), EZSP energy scan of all 16 channels, phone Wi-Fi scan, optional **test device** (mains plug carried around) read from HA.
- **HA side:** ZHA through the HA websocket (long-lived token: `zha/network/settings`, `zha/devices` incl. neighbours, `zha/device`, channel use from the ZHA config-entry diagnostics); Zigbee2MQTT through its frontend websocket `ws://host:8080/api` (bridge/info, bridge/devices, linkquality, `bridge/request/networkmap`), several instances.
- **Advice:** grades (RSSI ≥ −70 good / −85 fair; LQI ≥ 150 / 80), heat map, ★ suggested router spots (clusters of poor spots, 40 % towards good coverage), planning estimate from floor area + wall type, quietest channel from noise + Wi-Fi (Wi-Fi ch 6 here → Zigbee 15/20/25), coordinator sizing (one coordinator per network; second network only > ~150 devices or separate building).
- Protocol code tested on a JVM against simulated sticks (`apps/zigbee-survey/test/RadioTest.java`, also in CI). **Not yet tested with the real sticks.**

## Panel as the Zigbee coordinator in a client's house (D-033) – checklist
1. **Network cable to the coordinator panel** (P8 and X8 have a working Ethernet port, seen on .194 and .165; other models: check `eth0` in `panel_inventory`).
   Home Assistant by cable too. `/api/info` `net` must say `cable`.
2. Fixed IP for panel and Home Assistant in the router; `zigbee_z2m.bat <panel ip> -ha <Home Assistant ip>`.
3. **AJ Netweb Zigbee** as the add-on: it starts Zigbee2MQTT again by itself 5 s after a loss (at most 5 min between tries, never gives up).
   With the normal Zigbee2MQTT add-on: configuration `watchdog: default`.
4. Test before handing over: pull the panel's cable for 1 minute → devices work again without touching anything. Restart the router → same.
5. Leave it running for 24 h, then read `/api/info`: `zigbee_drops` 0, `zigbee_link` 0 repeated, `net_drops` 0.
- Reading `net_last_drop`: "router answered, Home Assistant did not" = server side (cable, switch, restart) · "router did not answer either" = the panel's own
  Wi-Fi / cable, or the router. Connection by Wi-Fi shows the signal; below about -70 dBm is too weak for a coordinator.

## Test the pairing button (C19, AJ Panel 0.25.1 + AJ Netweb Zigbee 0.2.0)
Home Assistant → Developer tools → States → `sensor.ajnetweb_zigbee`: the network must show this panel's IP as `panel` and a `pairing_entity`.
1. Panel → Settings (installer PIN) → Zigbee radio → **Pair a new device**: button changes to *Stop pairing (4:13)*, `pairing` in the sensor becomes true for this network only.
2. Put a device in pairing mode: "✓ <name>" appears on the panel within a minute.
3. **Stop pairing**: the sensor shows pairing off within 15 s.
4. Home with two networks: repeat on the second panel – only its own network opens.
5. Restart Home Assistant, open the page at once: "not ready yet – wait a minute", or the button; never the other network.
