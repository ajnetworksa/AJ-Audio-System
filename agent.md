# agent.md — Rules and context for anyone (human or AI agent) working on this project

Read this file first, then `docs/goal.md`, then the top of `docs/progress.md`.

## 1. Repository layout

```
AJ-Audio-System/
├── agent.md           this file — rules & context (read first)
├── CLAUDE.md, README.md, CHANGELOG.md, NOTICE.md, LICENSE
├── docs/
│   ├── goal.md            what we build, requirements, non-goals
│   ├── process.md         how we build, test, release, document
│   ├── progress.md        dated log of what was done + current status + next steps
│   ├── bug.md             every bug found (BUG-###), status open/fixed/wontfix
│   ├── bug_fix.md         how each bug was fixed (FIX-### ↔ BUG-###)
│   ├── troubleshoot.md    how to collect logs, read them, what each message means
│   ├── ui.md              screens & behaviour of phone app and panel app
│   ├── customer-videos.md customer how-to videos (rule 11)
│   └── youtube.md, zigbee.md, roadmap.md
├── apps/
│   ├── panel/           AJ Panel — runs on every panel (Android 8.1+, armv7 + arm64)
│   ├── phone-flutter/   AJ Audio Client (Android + iPhone)
│   ├── setup-flutter/   AJ Audio Installer
│   └── zigbee-survey/   AJ Zigbee Survey — phone app: USB Zigbee coordinator survey + PDF report
├── server/
│   ├── ha-addon/aj_music_assistant/aj/  the ONLY copy of our MA providers (ajsnap fork of snapcast, ajcast)
│   └── docker/          standalone image (copies aj/)
└── tools/               PowerShell/.bat helpers (install, logs, network tests)
```

This repo lives in the AJ workspace `D:\Devlopment\AJ\aj-audio` (GitHub `ajnetworksa/AJ-Audio-System`), next to
`aj-netweb-addon` (Home Assistant add-ons incl. the AJ Netweb dashboard and Room Access), `aj-netweb-platform`
(control plane) and `vendor` (panel system APKs, stock backups, the older numbered test scripts `1_…bat` … `25_…bat`).
Map: `..\README.md`. **Shared contracts: `..\INTEGRATION.md` – see §7.**

## 2. Devices (current lab)

| Name in MA | Model | IP | Android | CPU / ABI | Notes |
|---|---|---|---|---|---|
| P8_EN | Judian P8 (Tuya Zigbee gateway) | **192.168.8.194** (was .210) | 10 (SDK 29) | Allwinner A133, **armeabi-v7a only**, 1 GB | adb :5555, no root, SELinux permissive, root sshd (key-only) |
| M20_EN | Judian M20 | 192.168.8.73 | 10 | Allwinner | adb :5555 |
| smart / dsppa938t | DSPPA DM938T (built by YJY) | 192.168.8.46 | 8.1 (SDK 27) | Rockchip PX30, arm64 + armv7, 2 GB | Google Play Protect active, EShare (licensed) installed, YJY player has AIDL control |
| — | Raspberry Pi (HA OS + Music Assistant 2.10.9) | **192.168.8.5** eth / 192.168.8.6 wlan | — | arm64 | MA web 8095, stream 8097, snapserver 1704/1705 |
| — | Windows PC (build/adb host) | 192.168.8.143 | — | — | Android SDK at `%LOCALAPPDATA%\Android\Sdk` |

## 3. Hard rules

1. **Never** bypass licensing or authentication of other companies (Google Cast device auth, EShare licence, AirFly SDK). Say so and propose a legitimate route.
2. **No root required.** Everything must install with `adb install` / sideload. Don't depend on system signatures.
3. Panels are **32-bit on Judian** → every native lib must ship `armeabi-v7a`; Java-only preferred.
4. Every install on DSPPA may trigger **Play Protect** ("Unsafe app blocked") → target SDK ≥ 29 and tell the user to tap *More details → Install anyway*.
5. Before changing anything on a panel: **back up** the affected app/data (see docs/process.md §4).
6. Every bug you find → `docs/bug.md` (new BUG id). Every fix → `docs/bug_fix.md` with the same id. Update `docs/progress.md` at the end of each work session.
7. Don't guess API shapes: Music Assistant publishes its command list at `GET http://<ma>:8095/api-docs/commands.json` (copy in `New folder\logs25\commands.json`).
8. Keep the panel app **one APK for all panels**; device differences go in a capability table (zones, audio streams, YJY/Judian services) detected at runtime.
9. **Commit after every piece of work** – every change, fix, build, new script or doc update gets its own git commit right away, so the history shows *what* was done and *when*:
   - one logical change per commit; never leave work uncommitted at the end of a session
   - message: `area: what was done` (areas: `panel`, `phone`, `server`, `ci`, `tools`, `docs`, `legacy`), then a short body with **why** and any test result, e.g.
     `panel: show song in Judian player (DLNA bridge)` / body: `M20 needs 127.0.0.1; tested on P8 + M20`
   - mention the bug/decision id when there is one (`FIX-020`, `D-013`)
   - the subject line goes straight into the release changelog → write it for the owner, not for the code
   - add `[major]` to the subject for a big new feature (→ next minor version, e.g. v0.4.0), `[breaking]` when panels/phones must be reinstalled or reconfigured (→ v1.0.0); otherwise the release is a patch (v0.3.1). See `CHANGELOG.md`
   - never commit APKs/IPAs – CI builds them and they live only in GitHub Releases (`*.apk` is in `.gitignore`)
   - **bump the app version** whenever an app changes (panel: `versionName`/`versionCode` in its AndroidManifest; phone: `version:` in `pubspec.yaml`) – the version is in the release file name, so the owner can see which app is new
   - never commit tokens, passwords, keystores or logs (see `.gitignore`)
   - the owner pushes to GitHub; tell him when there are commits to push
10. **Every UI change is checked on a real panel before it counts as done.** After building, install the APK on the panels
   (`tools\deploy_ajpanel.bat` / `aj_tools`) – at least one big landscape panel and the 4" square one – open every screen you
   touched (also in Arabic / right-to-left and in the pearl look) and look at it: a photo or `tools\panel_screenshots.bat`.
   Check alignment (icons centred in their buttons, text not cut off, nothing overlapping), touch targets ≥ 44 dp, and that
   the screen still works with no data (empty page text). Until that is done the change stays "FIX PENDING TEST" in docs/bug.md /
   "to check on the panels" in docs/progress.md, and the commit says what was checked. A UI that was only compiled is not finished.
11. **Customer videos stay current.** Every change a customer sees or has to do (new/renamed screen, button, setting, step
   on the panel, phone app or server) adds or updates its row in `docs/customer-videos.md` in the same commit and marks videos
   whose steps changed `RE-RECORD`. A customer-visible feature without its video row is not finished.

12. **Standards for every change and every screen.** Follow [`docs/standards/WORKFLOW.md`](docs/standards/WORKFLOW.md) step by step
   (start, test, document, version, commit, hand-over) and, for anything a screen shows, [`docs/standards/DASHBOARD-RULES.md`](docs/standards/DASHBOARD-RULES.md):
   the panel, the AJ Netweb dashboard and the phone app must show the same rooms, devices, names, order, scenes, cameras and doors
   for the same HA user. Both files are identical copies of the ones in `aj-netweb-addon/docs/standards/` – change both together.

## 4. Key technical facts (learned the hard way)

- **Music Assistant API**: `POST /api` body `{"message_id","command","args"}`, header `Authorization: Bearer <token>`. Login: `auth/login(username,password,provider_id,device_name)`. Grouping: `players/cmd/set_members(target_player, player_ids_to_add, player_ids_to_remove)`, `players/cmd/group_many`, `players/cmd/ungroup`. Volume: `players/cmd/volume_set`, `players/cmd/group_volume`. Play: `player_queues/play_media(queue_id, media, option, …, user)`.
- **Snapcast wire protocol** (was implemented & verified in the removed ControlX Bridge, see git history): 26-byte LE header `type,id,refersTo,sent.sec,sent.usec,recv.sec,recv.usec,size`; types 1 CodecHeader, 2 WireChunk, 3 ServerSettings, 4 Time, 5 Hello, 7 ClientInfo.
- **Snapcast Android app** `de.badaix.snapcast`: `SnapclientService` is exported → `am start-foreground-service -n de.badaix.snapcast/.SnapclientService -a ACTION_START --es EXTRA_HOST <ip> --ei EXTRA_PORT 1704` (ACTION_STOP to stop). It discovers servers named `Snapcast*` on `_snapcast._tcp`.
- **YJY player (DM938T)** AIDL `com.yjy.musicplayer.IMusicplayerInterface` via action `com.yjy.musicplayer.ACTION.musicplayerAidl`, 4 zones; zone volume streams on U6/PX30: zone1 MUSIC(3), zone2 NOTIFICATION(5), zone3 ALARM(4), zone4 NOTIFICATION(5).
- **Control X (Auxdio) protocol**: UDP 40188 (device), broadcast 40189, multicast 234.1.1.1; frame `cmd(2) seq model/devID lang zone room len payload xor`. Full table in Project doc `yjy-controlx-bridge-plan.md`.
- **Network**: panels must reach the server over a **wired** server address; the Pi's Wi-Fi caused 0.6–13 s stalls (BUG-009).
- **Google Cast / Android Media Output**: impossible without Google certification (see docs/goal.md §4).

## 5. Build toolchain (no Gradle needed)

See docs/process.md §2. Cloud: `javac -source 8 -target 8` against `android.jar` + `core-lambda-stubs.jar` → `d8` → `aapt2 link` (from apktool jar) → add `classes.dex` → `uber-apk-signer`. SDK jars come from the owner's PC SDK (build-tools 35.0.0, platform android-35).

## 6. Communication with the owner

- Owner prefers: short, direct status; scripts he can double-click (`.bat`) that save logs to `logsNN\`; then "check the logs".
- Always say what a script changes vs. only reads.
- Timezone Asia/Riyadh.

## 7. Working together with AJ Netweb (add-ons, dashboard, control plane)

AJ Panel and the AJ Netweb add-ons run on the same Home Assistant and must agree. **`..\INTEGRATION.md` is the source of
truth** (name registry, contracts C1–C11, ports, debug table, open items). Before changing any of these, read the
contract and update that file in the same commit (contract text + change-log row + open items):

| If you change … | Contract | The other side |
|---|---|---|
| `/api/info` fields or admin endpoints (`PanelHttp.java`) | C1 | AJ Netweb agent `ajnetweb_tunnel/audio.py` whitelist, Installer |
| Room Access reading (`Dash.roomAccess`) | C2 | `ajnetweb_sharing` publishes `sensor.ajnetweb_room_access`; dashboard strategy reads it too |
| Device classification (`Dash.kindOf`, `isNoise`, word lists) | C3 | master is `aj-netweb-addon/ajnetweb-ui/src/core/model.js` – keep identical |
| Room names / order / "General" | C4 | dashboard `buildModel()` |
| Panel sign-in, HA user per panel, token names | C5 | Room Access matrix "Device room", wall-panel docs |
| HA storage keys `aj_panel_*`, labels `aj_*` | C6, registry | add-ons must not write them |
| Ports (8766, 6638, MA, Snapcast, AJ Cast) | Ports | Room Access guest portal 8097 = MA stream 8097 (O8) |
| Look / Arabic terms | C9 | AJ Netweb themes and i18n |

Rules: additive changes only (new optional fields, never rename/remove), one owner per name, both sides tolerate
missing fields; panel and dashboard must show the same rooms and devices for the same user. Work for the AJ Netweb
repos is done there (its own AGENTS.md: no model/AI names in commits or docs there); hand requests over through
`..\INTEGRATION.md` open items and the project docs `claude/ajnetweb-*.md`.
