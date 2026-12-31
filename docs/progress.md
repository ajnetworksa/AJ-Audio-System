# progress.md — What's done, what's next

Newest entries on top. Decisions are `D-###`.

## Current status (2026-11-09, evening)

- ✅ Music Assistant (HA add-on, Pi, **192.168.8.5**) groups 3 panels (P8_EN, M20_EN, smart) and plays in sync, audible.
- ✅ iPhone → AirPlay → MA group works.
- 🆕 **AJ Panel v0.1 built** (`apps/panel/releases/AJ_Panel_v0.1.apk`) – own sync player + now-playing card/screen/MediaSession + Pause here / Leave group. **Not yet installed** → run `tools\deploy_ajpanel.bat`.
- 🆕 **ajsnap provider v0.1** (fork, lower-latency defaults, `ajsnap/now_playing` with user) + Docker + local HA add-on packaging – **not yet built/deployed**.
- 🆕 Flutter phone app skeleton + GitHub Actions (APK + unsigned IPA) – **not yet compiled** (first CI run after push).
- 🆕 Local git repo created; owner pushes to GitHub.
- ⚠️ Android "any app": AJ Audio v0.1 (Java) untested (BUG-018); AriaCast receiver to try.

- 🆕 **AJ Zigbee Survey v0.1.0** (`apps/zigbee-survey`, phone + USB Zigbee coordinator): auto-detects EZSP/TI sticks, coverage survey on floor plans, ZHA + Zigbee2MQTT health, PDF report (D-022). **Not yet tested with the real sticks.**
- 🆕 **AJ Panel v0.2**: Judian panels keep their smart-home UI – the song is pushed into the Judian music player (DLNA metadata bridge, FIX-020). DSPPA uses AJ Panel's own screen/card.

## Next (in order)

1. **Test AJ Panel v0.1** on .210/.73/.46: deploy script → re-create the MA group with the new `ma_ajpanel_…` players → check sound, sync, card, Pause here, Leave group, reboot recovery. Log bugs.
2. **Install AJ Music Assistant** (local HA add-on, `server/README.md` A) → disable Snapcast provider, enable AJ Snap → panel shows "played by <user>". Then tune buffer (600 → 400 ms).
3. Push repo → check CI → install Flutter APK on Android + IPA via Sideloadly on iPhone.
4. AJ Panel v0.2: merge ControlX Bridge (YJY zones), Arabic UI, push updates from server (no polling), per-user permissions (R6).
5. Android "play my phone" → Flutter (platform channel, port of CaptureService) / try AriaCast.
6. ajsnap v0.2: keepalive / faster unavailable detection, per-panel latency trim from MA UI, scenes.

## Decisions

- **D-001** (2026-11-05) Music Assistant is the server/brain; panels join via Snapcast protocol. Reason: perfect sync, groups, AirPlay receiver, maintained.
- **D-002** (2026-11-05) No Spotify provider; users play from their own apps.
- **D-003** (2026-11-09) No attempt to appear as Google Cast (licensing). Android paths: own app capture, AriaCast, Bluetooth bridge.
- **D-004** (2026-11-09) Fork MA snapcast provider (`ajsnap`). ~~requires standalone Docker~~ → superseded by D-008.
- ~~D-005~~ superseded by D-007.
- **D-007** (2026-11-09) Phone app = **one cross-platform codebase (Flutter)** for Android + iOS. **No App Store**: Android = APK sideload; iOS = build `.ipa` on a macOS machine (GitHub Actions macOS runner or Codemagic — Flutter/iOS can't be compiled on Windows or in our cloud box) and install with Sideloadly/AltStore from Windows using an Apple ID (free ID = re-sign every 7 days; paid developer account = 1 year). Current Java app v0.1 stays as the reference/test client until the Flutter app replaces it.
- **D-008** (2026-11-09) Server runs **both ways from the same patch set**: (a) standalone Docker image and (b) a **local Home Assistant add-on** — both built `FROM ghcr.io/music-assistant/server:<version>` + our `ajsnap` provider + patches. On every MA update: bump the base tag, re-apply patches, run the test checklist. HA stays usable for other projects.
- **D-009** (2026-11-09) **User access (R6) uses Music Assistant's built-in users**: each MA user has a `player_filter` (allowed player ids; empty = all) enforced by `has_player_access()`; queues store the `userid` of who started playback → panel shows the user (R5). We only add what MA lacks (e.g. "may pause this panel" for guests at the panel).
- **D-006** (2026-11-09) One panel APK for all panel models; capabilities detected at runtime.
- **D-010** (2026-11-09) **AJ Panel is the primary panel app** – it replaces the Snapcast app and (later) ControlX Bridge. Panels get new MA player ids `ma_ajpanel_<mac>`.
- **D-011** (2026-11-09) "Who is playing" is served by our provider API (`ajsnap/now_playing`), not a core MA patch – fewer patches to re-apply on MA updates.
- **D-015** (2026-11-11) Phone side splits in two: **AJ Setup** (installer/admin app: rooms, groups, users, logs) and **AJ Audio** (optional client rooms remote). Same Flutter repo, two app targets. Clients mainly use AirPlay/Bluetooth to named groups.
- **D-016** (2026-11-11) "Take a break": saved groups are MA **dynamic sync groups** (members = preset pulled in on play, removable per session, dissolve on stop – checked in sync_group/player.py). Break = `set_members(remove=[me])` + panel stores {group, until/mode}; at expiry `set_members(add=[me])` if the session still runs; while on a break the panel removes itself again if a new session pulls it in. Works on stock MA; moves server-side into ajsnap later so it survives panel reboots/offline.
- **D-018** (2026-11-12) Android "any app → group" = AJ Audio Client capture → MA AriaCast Receiver (WebSocket PCM) + `select_source`; Media output stays Cast/Bluetooth-only (BUG-017). Apps renamed **AJ Audio Client** / **AJ Audio Installer**.
- **D-032** (2026-12-29) Standby screen = own file per panel (video / GIF / picture) or the clock; night always the clock; silent; customer branding is the customer's choice, never set by default.
- **D-033** (2026-12-31) Wall panels are the Zigbee coordinators, also at clients – no separate coordinator (owner). Coordinator panel by network cable, AJ Netweb Zigbee as the add-on (`zigbee.md`, checklist).
- **D-031** (2026-12-29) Panels look like our own product through AJ Panel alone, no separate launcher / settings app: device owner (extends D-024: home screen, status bar, lock screen) after the Judian account app is gone; every step reversible, no root.
- **D-030** (2026-12-25) Rooms without speaker cable = network speakers played by Music Assistant (AirPlay first, Google Cast second – no vendor API), the panel is paired 1:1 with its room's speaker (INTEGRATION C18). The panel's own MA player stays connected but hidden (identity, monitoring). In one house do not mix panel amplifiers and IP speakers if rooms must play in sync.
- **D-029** (2026-11-24) Zigbee2MQTT on the panels = new EmberZNet 7.4+ NCP firmware on the radio, flashed through its own serial bootloader over the AJ Panel bridge – tested on the spare S10A_EN (192.168.8.60) first (not the X8), only after a read-only probe (chip, bootloader) and a fresh network backup; way back = network backup, another .gbl, Tuya image if found, SWD dump. For several panels: one coordinator + panels as routers preferred over one Z2M instance per panel.
- **D-028** (2026-11-24) AJ Panel replaces the vendor apps as the panel's home screen: one native-Java app with the smart-home dashboard (v4 look) generated from Home Assistant areas/devices/entities, owner changes stored as differences in HA (frontend user data of the token's user, cached on the panel). Graphite default + pearl by day (auto by sun.sun, fixed per panel), full Arabic RTL UI, AJ branding only, owner name per site (EN/AR) shown on chosen panels, owner + installer PIN per panel. YouTube stays (with Google services, which it needs). Plan: "AJ Smart Panel – Complete System Plan" doc.
- **D-027** (2026-11-18) MA strategy: **official Music Assistant image + our own plugins on top** (AJ Snap, AJ Cast, later AJ API), not a fork. First new plugin: **AJ Cast** (AriaCast-compatible receiver with dead-sender detection, takeover and jitter buffer, port 12899); apps prefer it and fall back to the official AriaCast Receiver.
- **D-026** (2026-11-18) Panels update themselves from the GitHub release on a schedule (default nightly 03–05, never while playing); every push to main is a release, so a test period (hours after publishing) can hold the fleet back while one panel is tested.
- **D-025** (2026-11-18) The PC tools move into the Installer app ("Panel tools") via its own network-ADB client; the .bat tools stay for PCs. Radio network-key backup (zigpy) stays PC-only; the phone backs up the Tuya files.
- **D-024** (2026-11-18) Panel updates without a tap = AJ Panel as Android device owner (dpm set-device-owner over adb, once per panel); used only for PackageInstaller self-updates.
- **D-023** (2026-11-18) Self-healing for MA's AriaCast plugin: senders retry while it restarts and reload it when a dead connection blocks it (only if nobody really plays its source). Panels get a dedicated admin "repair token" from the Installer, used for nothing else; phones without admin rights ask a panel.
- **D-022** (2026-11-17) Zigbee site survey = separate plain-Java phone app **AJ Zigbee Survey** (USB-OTG coordinator + HA), not part of the Flutter Installer: needs USB-serial drivers + EZSP/ZNP in native code, testable on a JVM and buildable without Flutter. Stick is used read-only.
- **D-021** (2026-11-17) Branding: AJ Network Solutions logo (green building + Wi-Fi mark) as app icon of all apps and in the UI; colours navy #0A0F1A / #0B1220 + logo green #6BBC46 / #418331 replace the old blue/violet.
- **D-020** (2026-11-16) Volume: a panel changes only its own room; the whole-group slider exists only on the panel that started the music. Music started from a phone → panels only have their own volume.
- **D-019** (2026-11-15) Panel UI v2: Sonos-style player (rail, Playing, Rooms with Scenes + zone cards, Group sheet); owner found v1 looked like a web page. Supersedes D-017's layout.
- **D-017** (2026-11-11) Panel UI follows the DSPPA home look (clock, landscape, right rail, bottom now-playing bar); one APK, Judian keeps vendor UI + bridge.
- **D-014** (2026-11-10) One release signing key for all Android apps (CI secrets); iOS stays unsigned in CI (signed at install by Sideloadly/AltStore).
- **D-013** (2026-11-09) DSPPA panels use AJ Panel as their UI; Judian panels keep their smart-home UI and AJ Panel feeds the song into the Judian music player (DLNA metadata bridge).
- **D-012** (2026-11-09) Git repo local in `AJ-Audio-System`, owner pushes manually to GitHub.

## Log

### 2026-12-31 (night – O29, O30)
- **AJ Panel 0.25.1:** shared test home from AJ Netweb copied (`standards/conformance`), D12–D14 fixed (BUG-058): panel and dashboard now show the same for all 6 test users.
- Pairing button checked against AJ Netweb Zigbee 0.2.0 (C19): two mistakes found and fixed (BUG-059). **Real pairing on a panel still to test** – steps in `zigbee.md`.
- Customer video rows D5–D8 (O26, O30).

### 2026-12-31 (evening – Zigbee2MQTT stopped again)
- P8 .20 (0.22.0), 19.5 h after the start: `TCP socket error: read ETIMEDOUT` 09:17:55 → `Adapter disconnected, stopping`. Not BUG-054 (0 repeats, 0 damaged). The
  panel app ran on (uptime since 30 Dec 13:45), so the **network** between panel and Home Assistant was gone; which side is unknown → BUG-057.
- **D-033 (owner): wall panels are the Zigbee coordinators, no separate coordinator.** Checklist for a client's house: `zigbee.md`.
- **AJ Panel 0.25.0**: `NetWatch` + `/api/info` `net`, `net_drops`, `net_last_drop`, `zigbee_drops`, `zigbee_last_drop` name the side that failed. Compiled, JVM test
  passes; **to check on a panel**: pull the network cable / router off for 1 minute, read `net_last_drop`.

### 2026-12-31 (later – "check" list)
- **AJ Panel 0.24.0, Installer 0.8.1.** Same dashboard logic as AJ Netweb (`standards/DASHBOARD-RULES.md` D2, D4–D11): `features.scenes`,
  Studio options (`exclude_entities`, `hidden_areas`, `room_access` from the AJ Netweb dashboard), home room first, floors by level then
  name, rooms with sensors only are shown, room names cut only at a word end, order in a room = dashboard. Smart door stations: "Last visitor" picture, no polling (O20).
- Security leftovers (BUG-055): adb commands need the adb shell (`CommandReceiver`), `/api/settings` JSON body only. **Installer 0.8.1 first, then panels.**
- `/api/info`: `zigbee_role`, `zigbee_ezsp` (C1). Wi-Fi drop simulated with the real bridge class (BUG-056).
- JVM tests +16, conformance runner waits for T1. **To check on the panels:** order of rooms and tiles, a Studio-hidden room, sensor-only room
  page, "Last visitor", scripts/Installer against 0.24.0, Wi-Fi drop with Zigbee2MQTT, `ro.adb.secure` (below) – big landscape + 4" square, EN + AR.
- **Does every panel ask before a new computer / phone may use adb?** Only sure for the Judian P8 (asked for AJ Panel's own key). `panel_inventory`
  now records `ro.adb.secure`; see `troubleshoot.md`.

### 2026-12-31
- **No fixed server address (AJ Panel 0.23.0, Installer 0.8.0, client 0.9.0).** The apps started with our lab address
  192.168.8.5; at a client that had to be deleted by hand. Now the address starts empty and **Find the server on this network**
  searches the /24 subnet for Music Assistant (port 8095: `/info` with `server_id`, or its web page). Panels already signed in
  keep their address (Cfg writes the old default once). With no server set the panel does not start the sync player and the
  Zigbee port lets nobody in. DlnaMetaBridge no longer uses 192.168.8.1 to find its own IP.
- **Installer: update panels without signing in** (sign-in page → "Update panels without signing in"): finds the panels on
  the Wi-Fi, compares with the newest GitHub release, installs over adb (port 5555, "Allow debugging?" once). Panel admin
  calls still need a Music Assistant admin (not weakened).
- JVM tests: 4 new FindServer checks, all pass. Compiled only – **to check on the panels** (big landscape + 4" square,
  English + Arabic, pearl): Settings → Music → Find; Installer sign-in page and guest update; client sign-in Find.

- **AJ Panel 0.22.0 – Zigbee radio no longer depends on network timing (BUG-054, FIX-052).** P8 at .20 runs Zigbee2MQTT (HA at .3) with 7 devices; stopped twice. Next: watch `zigbee_link` for a week.

### 2026-12-29
- **AJ Panel 0.21.0 – pairing button** (C19) and router buttons only with router firmware; `tools\zigbee_z2m.bat` readies a panel radio for Zigbee2MQTT (first
  use: 192.168.8.20, HOST_FATAL_ERROR). Tool tested against a simulated radio; button not yet on a real panel.
- **AJ Panel 0.20.0 – standby screen with an own picture / GIF / video (D-032)**, clock stays the default; `tools\panel_standby.bat`. First use: SHAHIL
  resort (logo animation + 3D flyover made from the site plan, 4 panel sizes). Compiles; **not yet seen on a real panel** (check video + music together on a 1 GB P8).
- **AJ Panel 0.19.0 – AJ-only mode (D-031)** + `tools\panel_aj_only.bat`: home screen fixed, Android swipe-down replaced by ours, stock apps hidden, Settings → Panel.
  Cause of "not default" on the P8s: BUG-052. Script run against a simulated P8 (5 cases incl. undo); **not yet on a real panel** (next: 192.168.8.208).
- BUG-053: the music screen's Settings button skipped the owner PIN.

### 2026-12-25
- **AJ Panel 0.18.0 – pair a panel with an IP speaker (D-030, C18)** for a customer without speaker cable (Lithe Audio Pro planned): Settings →
  Speaker, `/api/settings` `speaker_id`/`speaker_name`, `/api/info` `speaker_id/_name/_ok`. Built + JVM test; **no real speaker tested yet**.
- Fixed the JVM test "bad token" (still expected the message from before 0.17.5; the GitHub APK build stops on a failing test).
- Next here: Installer "Speaker" page (pair + hide the panel's own player in MA) · rooms with several IP speakers (pair with a group) ·
  test with one Lithe Audio speaker before ordering for the whole house.
- P8 192.168.8.53: radio on EmberZNet 7.5.2 (EZSP v13); vendor launcher removal (debloat stage 2) still open.

### 2026-12-17
- **AJ Music Assistant 2.10.16-aj1:** rebased on Music Assistant 2.10.16 (last 2.10 patch release; upstream Snapcast changed
  only player.py – announcements restore the group's stream). Our AJ Snap changes merged, AJ Cast imports checked. To install:
  HA → Add-ons → AJ Music Assistant → rebuild/update.
- **MA 2.11.0 not yet:** 2.11 splits players and protocols (new random player ids for new players, the Snapcast provider
  rewritten around `PlayerProtocol`). Needs its own test (panel player ids, groups, `ajsnap/*` API, client app) before we move.
- Panel 0.17.5: Chrome on the Apps page (BUG-050); no HA admin notifications in the bell, rejected token not retried (BUG-051).

### 2026-12-12
- **Security review** (aj-audio): AJ Panel 0.16.2 + Installer 0.6.0 – LAN API closed to web pages, `/api/settings` values in a
  JSON body, 429 after 10 wrong admin tokens (BUG-048, C1); CI read-only tokens + pinned actions + pinned Flutter; one copy of
  the AJ Snap/AJ Cast code; APKs out of git; proprietary LICENSE; docs moved into `docs/`.
- **AJ Panel 0.16.3:** Edit on a Home tile offers only "Remove from Home" – "Hide on this panel" there also took the device
  out of its room (BUG-049). In rooms the button is now "Hide everywhere on this panel". **To check on the panels.**

### 2026-12-11
- **AJ Panel 0.16.1** (owner's photos): garage door / curtain buttons follow the state – Open greyed when open, Close when
  closed, Stop only while moving (BUG-046); rooms with only wall switches get the card switch + count, garage doors a chip,
  "_2 L1" → "2 L1" (BUG-047). **To check on the panels.**

### 2026-12-10 (evening)
- **AJ Panel 0.16.0** – dimmer card redesigned with a vertical brightness bar (drag), colour lights show their colour; light
  sheet gets colour (hue bar + quick colours) and white temperature; cameras faster (HA-resized stills, cached last picture,
  live view decodes only the newest frame – BUG-045). JVM test passes, APK builds. **To check on the panels.**

### 2026-12-10 (later)
- **AJ Panel 0.15.0 – edit mode on the panel**: ≡ → Edit Home (energy card on/off – now off by default –, Home tiles order /
  remove / add, automatic), Hidden on this panel (show again); long press tile → Edit (Home, hide, earlier/later on that page),
  long press room card → order / hide. **Night security view** in the screensaver (red glow + what is open/alarming).
  Room temperature from the AC when the room has no sensor. JVM test passes, APK builds. **To check on the panels.**

### 2026-12-10
- **AJ Panel 0.14.0 – pages from the owner's photos (big landscape panel).** Rooms cards look finished (status line, count chips)
  and have a lights switch per room; Scenes page shows only room scenes + label "AJ show"; Security = alarm bar (arm/disarm,
  code pad) + alerts + locks + areas, gates moved to the Door page; Door page shows the door station any time (live picture +
  Talk – before only when it rang, which is why "the intercom" seemed missing while Open worked); Apps hide vendor apps,
  long press = hide / app info / uninstall; Settings back arrow centred (BUG-044). Owner decided: scenes "rooms + chosen",
  security "alarm + areas", room switch "lights only", apps "hide vendor/system". JVM test passes, APK builds.
  **To check on the panels** (new rule agent.md §3.10). Door station "Talk" without a ring needs the Intercom add-on to accept
  `/door/webrtc` outside a call – if it refuses, O20 for the add-ons chat.

### 2026-12-08 (integration check)
- **AJ Panel 0.13.4 – crash reason for AJ Netweb (BUG-043/FIX-041, C1).** `/api/info` adds `crash_info` (first 200 characters of the
  last crash, tokens blanked) next to the `crashed` flag, so platform alerts say why. INTEGRATION: C1 field, Ports row 8094 (AJ Music
  Assistant add-on page, ingress), open item O18 for the agent whitelist.

### 2026-12-08 (later)
- **AJ Panel 0.13.3 – Home Assistant on port 80 (BUG-041/FIX-039).** The lab Pi was re-installed; Home Assistant OS
  installed since 2026.8 listens on port 80 instead of 8123, so panels (default address `<Pi>:8123`) lost Home
  Assistant. The panel now finds the port itself (8123, then 80) for addresses without a port; explicit ports unchanged.
- **Intercom talk-back needs https in browsers – panels are fine (BUG-042/FIX-040).** Checked the call screen: its page
  runs inside the app as `https://ajpanel.invalid/`, so the microphone works over plain http to Home Assistant. Fixed the
  order on outgoing calls (wait for the microphone permission first). Phones/PCs at home get their own https address from
  AJ Netweb Remote Access 1.5.0 (INTEGRATION C17).

### 2026-12-08
- **AJ Panel 0.13.2 – Settings looks like settings (BUG-040/FIX-038).** Owner's photo of the 4" panel: Settings was the old
  player screen (cover, "Nothing playing", transport) with status and log, everything cut off. Now sections (Status, Sign in,
  Home Assistant, Look & screen, PINs, Music, Updates, Diagnostics) – list + section side by side on wide panels, list → section on
  4" panels; labels above fields, switches, the log only under Diagnostics.
### 2026-12-06 (evening)
- **AJ Panel 0.13.1 – look fixes from the owner's photos (BUG-039/FIX-037).** Splash text centred; weather hours no longer cut off on 4" panels; long low landscape panels (PX30 bar screen) get the big layout again (compact only for about-square screens); tapping the weather opens a real weather sheet (now, details, next hours, next days; EN/AR). CI test compiles `YouTube.java`. Needs a check on all three panel sizes.

### 2026-12-06 (later)
- **YouTube without Cast and without a web page (C16).** Question: put a YouTube web page inside AJ Panel? No – Google blocks
  Google sign-in in apps' built-in web pages (`disallowed_useragent`; getting around it would break rule 1), WebView 61 on
  the PX30 panels is too old for YouTube, and a web page's sound can't go to other rooms. Instead: Music Assistant's
  **YouTube Music provider** (installer adds it once, YouTube Music Premium, cookie + PO token add-on – `youtube.md`).
  A YouTube video id is also a YouTube Music id → any link plays as `ytmusic://track/<id>` in every room in sync.
- **AJ Panel 0.13.0**: YouTube app → Share → **"Play in my rooms"**; paste a YouTube link in Music search; **▶ YouTube** button
  on the Music page when the panel has the YouTube app; YouTube Music search results marked "YouTube". JVM test 64/64.
- **AJ Audio Client 0.8.0 (O16)**: Playing tab starts with **my room** (play/pause/next/volume/mute/leave group); new
  **Music tab** (songs, my playlists C15, albums, artists, radio, recent, search incl. YouTube Music, paste a YouTube link,
  + add to my playlist, long press = next / queue) – plays straight on a room/group through Music Assistant, no Cast.
  Android: YouTube → Share → AJ Audio Client; **offers "Play in <my room>"** when another app starts playing (notification
  access; Spotify → Spotify Connect hint, YouTube → Share tip; "Not now" = 1 h quiet); Play my phone **reconnects** after
  Wi-Fi drops (90 s) and can **stop after 2 min of silence**; no polling in the background, backoff when the server is away;
  settings sheet. Checked here: Dart/Kotlin parse, Java compiles; real build in CI → **test on phones**.
- INTEGRATION: C16 + registry row, O16 built, **O17 dashboard Music card** for the other chat (HA app on Android/iPhone, no Cast).

### 2026-12-06
- **AJ Panel 0.12.0 – 4" panels + my playlists.** Inventory of the new 4" panel (Sznaner, `A47B44P00326`, .134): Rockchip PX30/RK3326, 1 GB, **480×480 @160 dpi**, Android 8.1, vendor home `com.sznaner.bgmz9`, WebView 61. The 1280×800 dashboard shrank to half size there (photo). New **compact layout** (screens < 600 dp): full-size units, bottom bar instead of the side rail (scrolls when there are many pages), Home in one column (clock + weather, now playing, tiles 2 per row), every page max. 2 columns, shorter tiles, cameras one per row, ring popup buttons two per row, music screen at 0.8 scale with the bottom bar and songs one per line.
  - **Music: songs first, only MY playlists.** Tabs Songs · My playlists · Albums · Artists · Radio · Recent; the hundreds of provider playlists are hidden. **+** on a song = add to one of my playlists or a new one (mine or shared). Owner in the name: `Chill (@ahmed)` / `Party (@all)` (INTEGRATION C15), user from MA `auth/me` → every person signs in with their own MA user.
  - Talk page works on WebView 61 too (no addTrack → addStream; tested in Chromium with addTrack removed).
  - INTEGRATION: C15 playlists, O15 music permissions in Room Access (one place for smart + audio rights), O16 client app.

### 2026-12-01
- **AJ Panel 0.11.0 – talk to the door station + room-to-room calls (C13, O13 part 2).** Ring popup gets **Answer** (Intercom 1.10+ panel route: `/door/call answer` → WebRTC with the station via `/door/webrtc`, go2rtc in HA does the talk-back), Mute, Hang up; the station's video fills the screen while talking. **Door page → PANELS**: other AJ panels (intercom displays) with **Call**; incoming calls ring full screen with Answer / Reject (busy → caller told). The panel registers itself as a display (name + room) while the add-on's `/events` stream is open. Talk runs in Android's own WebView WebRTC (`assets/rtc.html`, loaded as `https://ajpanel.invalid/` for microphone access, no network loads) – no native library, APK size unchanged. Music on the panel is muted only here during a call and comes back after. Talk page tested in headless Chromium (two pages connect, mute, door offer receives video). **Not yet tested on real panels** – especially the DSPPA's Android 8.1 WebView.
- **AJ Panel 0.10.0 – cameras, door station, bell, per-panel features (INTEGRATION.md C2, C12–C14, O13 part 1).** Uses what the AJ Netweb add-ons now publish:
  - **Cameras** page + each room's cameras on its room page: HA `camera.*` entities (CCTV & NVR Studio 1.5, option `ha_camera_entities`), stills via `/api/camera_proxy/…` every 10 s, tap = full-screen live MJPEG (`/api/camera_proxy_stream/…`), all with the panel's own HA token – no camera passwords on panels.
  - **Door ring popup** over any app when `sensor.ajnetweb_doorbell` rings: station, live camera (or the ring snapshot), ring tone, **Open** per allowed door (owner PIN), closes when the ring ends / another screen answered / after `show_seconds`. **Door** page: doors with Open, last visitors with snapshots.
  - **Bell** in the header: unread count + list of HA notifications (`persistent_notification/subscribe`), doorbell rings and active alarms; "Mark all read" per panel.
  - **Per-panel features** from Room Access (`users.<id>.features`): cameras all/rooms/list/none, door_station, open_doors, intercom, notifications; an entry with only `features` = whole home. Doors open through the Intercom panel route (`:8091/api/panel/door/open`, add-on checks `open_doors` too) or the `input_button.ajnetweb_open_door_<n>` helper on older add-ons.
  - Rail fits up to 9 pages (items shrink). JVM test: +6 checks (cameras, features).

### 2026-11-26
- **S10A radio flash (D-029): radio silent afterwards.** EmberZNet 7.5.2 NCP (Lidl/TYZS4 build, 115200 RTS/CTS) uploaded through the stock bootloader (208 kB accepted), but the radio sends 0 bytes to every probe (EZSP 3 bauds, bootloader, CPC, Spinel, router; RTS/CTS on and off), also after a power cut → needs SWD (cover open, ST-Link/J-Link). Panel works; no other panel gets flashed until the S10A was read over SWD. `zigbee_fw.bat -identify` added.
- S10A_EN (192.168.8.60) chosen as the radio-firmware test panel. `zigbee_test -on` there: gateway disabled, bridge up, but the network backup failed – the Python venv still pointed to the old project folder (BUG-038/FIX-036, scripts rebuild it now). After moving the old venv aside: `zigbee_fw` probe = EZSP v7 / EmberZNet 6.5.0 build 188, **Gecko bootloader 1.8 present**, EFR32 (micro 24), network backed up. Next: module photo → pick the image.

### 2026-11-24
- **Zigbee radio firmware change prepared (D-029), nothing flashed.** `tools\zigbee_fw.bat`: default = READ ONLY probe (fresh network backup, EZSP/stack version, board, radio IEEE, bootloader yes/no, copies any Tuya radio-firmware file); `-flash <gbl>` (typed FLASH, bridge without flow control while the bootloader runs, universal-silabs-flasher over the bridge, probe after), `-revert`, `-restorenet`. **Panel 0.9.7:** bridge speed + flow control as settings (`zigbee_baud`, `zigbee_flow`), `/api/info` `zigbee_serial`. zigbee.md: four-level backup plan, steps, Zigbee2MQTT over `tcp://panel:6638`, several panels. Found: the 2026-11-17 network backup = EmberZNet 6.5.0.0 build 188, EZSP v7, chip unknown; no Tuya firmware file kept on the panel.
- **Panel 0.9.6 (BUG-037/FIX-035):** centred texts really centred (empty pages, sheet buttons, PIN pad, music tabs); empty Rooms/Scenes without Home Assistant show the sign-in card. px30 (now **192.168.8.115**, panels.txt still says .166; Android 8.1, 1440×720, not signed in to HA yet) drops its music connection every 1–2 min on Ethernet with constant "Not enough frames" while resampling 48→44.1 kHz – the light-converter fallback now also counts socket aborts so it kicks in.
- **Panel 0.9.5 – dashboard really connects to Home Assistant (BUG-036/FIX-034).** logs32 (P8): signed in as `p8`, but `ha` = "connection lost: Stream closed.", 0 tiles, dashboard rebuilt every 2–6 s. Cause: the first message sent from Android's main thread (saving the panel settings into HA) threw NetworkOnMainThreadException and the client closed the connection. Now one sender thread writes everything; test reproduces the old failure.
- **Panel 0.9.4 + Installer 0.5.9 – panel sign-in where you expect it (BUG-035/FIX-033).** The "Connect Home Assistant" card and red header chip open a sign-in sheet on the dashboard (address, username, password, also Music Assistant); Settings → Smart home dashboard starts with username/password + Sign in (token paste = Advanced). Installer: Rooms → panel → **Sign in panel** (`POST /api/login`) and shows the panel's Home Assistant state + user.
- **Workspace + contracts.** Repo moved to `D:\Devlopment\AJ\aj-audio` (restored from the full history after the old folder was deleted; tools/, logs and the Zigbee backup kept). `..\INTEGRATION.md` = shared contracts with the AJ Netweb add-ons and control plane (name registry, C1–C11, ports, debug table, open items O1–O8); agent.md §7, CLAUDE.md and the AJ Netweb AGENTS.md files point to it. **AJ Panel 0.9.3** classifies devices exactly like the AJ Netweb dashboard (`model.js`): gates (gate/garage covers, door/gate relays → Open), switches named like lights → lights, noise names and plain buttons skipped; rooms by floor then name, "General" for no room; Room Access matched by user id or display name (as the dashboard does). Found: Room Access guest portal and Music Assistant's stream both use port 8097 (O8).
- **AJ Panel 0.9.2 – AJ Netweb Room Access decides what a panel shows.** The panel reads its HA user (`auth/current_user`) and the add-on's `sensor.ajnetweb_room_access` (Room & Guest Pass Studio, User Room Matrix): a listed non-admin user gets only its ticked rooms and opens on its "Device room"; admins / unlisted users see the whole home; smoke/gas/leak alarms always show; changes apply live. `/api/info` reports `room_access`. Label `AJ hide` still hides single devices. Requests to the add-on (per-device exceptions, enforced panel pass with live state) handed to the AJ Netweb chat: project doc `claude/ajnetweb-room-access-for-panels.md`.
- **AJ Panel 0.9.1 – one system.** Music screen uses the dashboard's rail, look (graphite/pearl), colours and Arabic (RTL, ~100 texts translated); its own tabs Playing · Library · Speakers sit on top; Settings follows the look. **Panel sign-in with username + password** (Settings, `/api/login`, adb LOGIN `which=both|music|home`, aj_tools **h**): the same user signs in to Music Assistant (rooms it may play = MA user's allowed players) and Home Assistant (HA login flow → the panel makes its own long-lived token "AJ Panel · <name> · <id>", deletes its older ones, revokes the session; password never stored). **What a panel shows is set in Home Assistant with labels**: `AJ hide` (never), `AJ <username>` (once used, that panel shows only those + `AJ all`), on entities, devices or areas. Test covers login (right/wrong password, token clean-up) and labels. YouTube: stays the official app (Google sign-in, Google services kept) – our own client could neither use the user's login without an API project nor send its sound to other rooms (YouTube API rules); the official app's sound goes to other rooms with Share (Android 10+ panels; not the DSPPA on 8.1).
- **AJ Panel 0.9.0 – smart-home dashboard (D-028, phases 2–3 of the system plan).** New start screen `HomeActivity` (app icon + home screen via HomeAlias; the music screen is now the Music button): nav Home · Rooms · Scenes · Climate · Music · Security · Apps · Settings, header with room / owner name, live chips (open garage/doors, smoke/leak, HA offline, Zigbee). Home = v4 bento: clock dial + weather (HA weather + hourly forecast), now playing (art, progress, controls), this room's tiles (auto: AC, dimmer, scene, curtain, lock, …) and energy today (HA energy prefs/statistics, hourly bars, vs yesterday). Tiles: dimmer (glow lamp, tap-to-set brightness bar), light/switch/fan (toggle), curtain (Open/Stop/Close, position), AC (+/−, mode), lock (lock in one tap, unlock only from the sheet and behind the owner PIN), scenes/scripts (RUN), long-press = detail sheet (big sliders). Rooms page (cards with lights on, temperature), room page, scenes (this room / whole home), climate (ACs + room temperature/humidity), security (locks, alarm, doors/windows, motion, smoke/leak), apps (YouTube first). Screensaver after 3 min (dim, night 3 %, owner name, song), splash with AJ logo + owner name.
- Every card is one self-drawing View (no WebView, no blur, no nested layouts); a state change redraws only that entity's tiles. Sizes in 1280×800 design units → DSPPA 1024×600 looks the same; squarer/portrait screens get a scrolling compact layout. Graphite/pearl skins, Arabic strings with full RTL mirroring (Latin digits).
- `Ha` = own Home Assistant WebSocket client (`Ws`: RFC 6455, fragments, ping/pong, wss) with token auth, registries, states, state_changed, registry-change refresh, service calls, frontend user data, weather forecasts, energy statistics; reconnects 2–60 s, "token rejected" state. `Dash` builds rooms/tiles (skips hidden/disabled/config entities, our own players, scripts with fields; names cleaned of the room name; panel room matched by name) and applies the owner's differences (hide, names, kinds, order, move, Home tiles). JVM test `apps/panel/test/HaTest.java` with a mock HA server (34 checks: >64 KB fragmented messages, reconnect, bad token) runs in CI.
- Settings: Home Assistant address + token, look, language, this panel's room, owner name EN/AR + show, screensaver, owner/installer PIN, dashboard on/off – on the panel (Settings → Smart home dashboard), over `/api/settings` and the adb CONFIG broadcast; `GET/POST /api/dashboard` for the Installer editor; `/api/info` reports ha, look, lang, pins, tiles. PC: `aj_tools` **h** sets HA token/look/language/owner/PIN on chosen panels (token typed by you, not stored by the script); status shows HA. Debloat keeps YouTube + Google services/Play Store by default (YouTube needs them), `-noYoutube` removes them.

### 2026-11-18
- Deploy log: Judian X8/P8 refuse device owner ("already some accounts on the device"). Panel 0.8.6 adds a second silent path: AJ Panel installs its own update over the panel's local adb (127.0.0.1:5555, `cmd package install`), after ONE "Allow debugging" tap on the panel (triggered by deploy, `panel_silent_updates.bat`, Installer 0.5.6 Panel tools / Update panels / Automatic updates). `/api/info` silent_via = "device owner" | "local adb". HA log "No ZHA gateway exists" = ZHA still can't start on the X8 radio (serial flags) – waits for Panel 0.8.5+.
- Panel 0.8.5: Zigbee serial flags – the per-flag stty still left icrnl/ixon/ixoff/iuclc… ON on the X8 (bridge log), so each flag is now read back and, if still wrong, set with the opposite spelling (toybox stty inverts some); stty's own messages are logged. `/api/info` reports `repair_ready`; Installer 0.5.5 hands the AriaCast repair token to every panel that lacks one when it opens (X8's Share failed: "no admin right to reload"). Installer logs: long-press to select + "Copy all". `tools\aj_tools.bat`: one PC menu (status of all panels, deploy, silent updates, logs, locate, restart, reboot, Zigbee) with a per-site `tools\panels.txt`. Removed the old Java AJ Audio app and ControlX Bridge (apps/phone-android, legacy/) from repo + CI. New `roadmap.md`: central portal + alerts, licensing, MA strategy.
- DSPPA keeps dropping its sync connection while playing (snapclient "Time sync request failed" every 10–20 s, "Not enough frames"). Panel 0.8.4: after 3 such drops in 5 min on a panel whose output isn't 48 kHz it stops converting 48→44.1 kHz inside snapclient and lets Android convert (lighter on the DSPPA's CPU); logged, `resample` reported in /api/info and settable via /api/settings. Panel log no longer shows harmless libEGL warnings. Diagnostics (Installer 0.5.4, collect_logs) add CPU (top) and Wi-Fi signal.
- **Locate:** Installer 0.5.3 has a Locate button (Find & set up panels, Rooms & panels, Panel tools). Panel 0.8.3 (`/api/locate`, no login needed – harmless) switches the screen on, flashes it green/white with the room name + address over any app and beeps 5× on the alarm channel; tap the panel or 30 s to end. Without AJ Panel 0.8.3 Panel tools at least wakes the screen over adb.
- `tools\panel_debloat.bat` / aj_tools `d`: removes apps the panels don't need (`pm uninstall -k --user 0`, no root, `-restore` puts them back). Dry run by default; stage 1 = extras, test tools, downloaded media apps, Google services/Play Store, EShare, Judian gallery/intercom/OTA; stage 2 (only when our smart-home UI exists) = vendor home screens + vendor smart-home/music/Tuya apps, AJ Panel made home screen first. Never touches core Android, WebView provider, keyboard in use, hardware services (jdservice, yjyservice, smatek, sznaner relay/knob/485), Judian Zigbee gateway, AJ apps. Test on one panel (P8) first.
- `tools\panel_inventory.bat` / aj_tools `i` (read only): complete hardware + software inventory per panel (SoC, CPU, RAM, storage, screen, input/touch/keys, sensors, audio, network, serial/GPIO/LEDs/USB, vendor services, packages + home app + WebView, running processes by RAM, settings, power) + screenshot → tools\inventory\ – basis for our own lightweight smart-home panel app.
- App icons per app (tools/make_app_icons.py): AJ logo with a short label under it – SETUP (Installer), AUDIO (Client), PANEL (Panel); badges dropped (owner didn't like them). CI copies apps/branding/<aj-setup|aj-audio>/ per app; panel icons in apps/panel/res. Installer 0.5.8.
- Client 0.7.8 / Panel 0.8.11: group volume sliders read MA `group_volume` (average of the rooms) – a sync group's `volume_level` is empty, so the client slider sat at 0 while playing.
- Panel 0.8.10: logs32 – X8/P8 sync stream clean, but the DLNA bridge re-pushed the same song into the Judian player 4–7×/min (cover URL changes every few s during phone sharing) and each push restarts that player (SetAVTransportURI+Play) → audible drops on Judian panels. Now the song key is title+artist; a new cover is pushed once, ≥20 s later. Panels without a Judian renderer (px30) stop retrying every 30 s (log once, retry every 10 min). DSPPA still has bursts of Wi-Fi sync drops.
- AJ Music Assistant 2.10.9-aj6 (AJ Snap): a panel whose sync connection drops is kept "available" and in its group for 20 s; only longer is it unavailable. Wi-Fi panels (DSPPA has no LAN port, M20) reconnect within 1–3 s, so MA no longer dissolves/re-forms the group for everybody – the dropping room just has a short gap. aj_tools `w`: fewer background Wi-Fi scans + Wi-Fi never sleeps on chosen panels (undo with u).
- M20_EN (the group leader, not in panels.txt): clock zone wrong (log 02:51 while it was 10:51 → UTC-5 zone instead of +03), "Login needed", no silent updates, and its sync connection dropped every 20 s – 2 min (time sync timeouts) → as group leader each drop made MA dissolve + re-form the group. aj_tools `t` sets time zone + automatic time over adb (`service call alarm 3 s16 <zone>`); /api/info has `clock` + `time_zone`.
- Panel 0.8.8: logs32 (AJ Music Assistant, phone sharing to the 6-room group): X8/P8/px30 played without a single sync drop (ajtty: Zigbee serial clean, HA connected; silent updates on all panels). The DSPPA lost its sync connection twice (time sync timeouts) and its auto-rejoin fired 5× in 17 s while still disconnected → MA "smart can not be grouped" + group re-formed each time. Rejoin now waits until the connection is up 8 s, max once per 30 s, 3 tries. MA also kept "dissolving and re-forming" the saved group with leader **M20_EN** (not in panels.txt, no log) – to check.
- Client 0.7.7: saved groups can be renamed (Groups → ⋮ → Rename / change rooms; also renames the AirPlay receiver; needs an MA admin login like the Installer).
- logs32 (0.8.6): X8 Zigbee – the radio's reset reply now arrives correctly (`1a c1 02 0b 0a 52 7e`), but toybox stty still could not clear `icrnl ixon ixoff ixany …` (stty readback), and HA gives up after 15 s every time. Panel 0.8.7 ships **ajtty** (`apps/panel/native`, ~3 KB static ARM helper, raw termios ioctl, no libc) and uses it before stty: iflag/oflag/lflag = 0, 115200 8N1 RTS/CTS; checked on a pty (bytes c1 0d 0a 11 13 52 pass unchanged). X8 Share failed with "no admin right to reload" (no repair token yet) – AJ Cast makes the reload unnecessary. X8/P8 silent updates still off (local adb not paired yet). collect_logs: UTF-8 output (garbled "–"), panel JSON says charset=utf-8.
- **AJ Cast plugin (D-027):** `server/ajcast-provider/ajcast` in AJ Music Assistant 2.10.9-aj4 (add-on build copies it, CI import check covers it). Fixes the two sharing problems at the server: dead sender blocking everyone (heartbeat + takeover, no reload needed) and stutter on Wi-Fi gaps (160 ms jitter buffer with silence fill, trim > 500 ms; simulated: no gaps up to 120 ms network gaps). Panel 0.8.7, Client 0.7.6, Installer 0.5.7 use it automatically.
- **Automatic scheduled updates (D-026):** Panel 0.8.2 checks GitHub hourly and installs a newer release by itself when: automatic updates on (default), silent updates on (device owner), inside the time window (default 03–05, panel clock) on an allowed day, the optional test period after publishing has passed, nothing plays and nothing is shared. A failed version is retried after 6 h. Installer 0.5.2: Update panels → Automatic updates (on/off, window, days, test period) for all panels; switches silent updates on where missing. Settings over /api/settings and the adb CONFIG broadcast.
- Installer 0.5.1: "Update panels" installs over the network (adb, no tap) and switches silent updates on; old way (panel's own installer) only as fallback. Panel 0.8.1: Settings screen scrolls (settings and log share the space – the DSPPA's 552-px-high screen cut options off).
- **Installer 0.5.0 – Panel tools (no PC needed, D-025):** built-in network ADB client (Adb.java: CNXN/AUTH with the app's own RSA key – panel asks "Allow debugging?" once –, shell + streamed `cmd package install`; signature/key format verified on the JVM and against a fake adbd). Per panel: install/update AJ Panel (GitHub or APK file) incl. everything deploy_ajpanel does (permissions, silent updates, server + token + repair token, stable player id), repair set-up, silent updates on/off, diagnostics log (share), restart app/panel, Zigbee radio → Home Assistant (backs up .jd-tuya to the phone first) and back to Tuya. "Find & set up panels" opens it for devices without AJ Panel. Panel 0.8.0 accepts repair_token over adb.
- **Silent panel updates (D-024):** AJ Panel 0.7.9 can be the panel's Android *device owner* (set once per panel with `tools\panel_silent_updates.bat`, also done by deploy_ajpanel). Android then installs AJ Panel updates (Installer bulk update, GitHub auto-update) without a tap. No other policy is used; `-off` gives the role back. Fails harmlessly on a panel with a signed-in account. Installer 0.4.2 shows "installs by itself". Phones can't do this (Android rule) – the phone apps still ask once per update.
- Stutter when playing from the phone: the AriaCast plugin has no buffer of its own and 0.7.4's trimming kept its queue almost empty, so every Wi-Fi hiccup of the phone became a gap in every room. Senders now keep a ~160 ms cushion on the server (pad a little silence when nearly empty, max once per 15 s, self-disables if it doesn't hold; trim only above 400 ms) and the phone holds a low-latency Wi-Fi lock while streaming (no power-save gaps). Client 0.7.4, Panel 0.7.8.
- logs32 review: X8 serial port confirmed wrong (`istrip inlcr igncr icrnl ixon ixoff iuclc ixany iexten` all ON; RSTACK arrives as `61 02 0b 0d 72`) → fixed in 0.7.6. DSPPA (Wi-Fi, ping 4–57 ms) loses its sync connection a few seconds after joining (snapclient "Time sync request failed: Connection timed out"), MA then drops it from the group → **Panel 0.7.7 rejoins by itself** (only after a connection hiccup, never after Leave/Break, max 5 tries). Server-restart retries are logged once ("music server not reachable … back after N s") instead of hundreds of error lines. X8/P8 (Ethernet) no errors.
- **Zigbee/ZHA root cause found:** toybox `stty raw` on the Judian panels left istrip/iuclc/inlcr ON (bridge log: radio's RSTACK `c1 02 0b 0a 52 7e` arrived as `61 02 0b 0d 72 7e`) and re-running it flipped flags – ZHA worked once, then retried forever. Panel 0.7.6 sets every serial flag on its own, reads them back and reports any still wrong (status + log). `tools\collect_logs.bat` gathers all panel logs (logcat, AJ log, /api/info, clock, network, serial, audio) into tools\logs32.
- **Self-healing AriaCast (D-023):** MA's AriaCast plugin keeps a dead sender connection forever (no heartbeat) and refuses everyone with 403; after a reload/restart its port is closed for seconds. Panels and phones now wait for a restarting plugin, and on 403 check whether anybody really plays the AriaCast source – if not, they reload the plugin (`config/providers/reload`): phones with an admin login directly, otherwise via a panel (`/api/repair_aria`); panels use a `repair_token` (admin long-lived token) that the Installer hands over when connecting a panel. Rate-limited, never interrupts a real share.
- Client 0.7.3: tabs **Playing / Groups / Rooms**; Playing = big player (cover, title, room/group, transport, volume) for whatever plays, chips to switch; volume slider sends while dragging and no longer jumps back. "Play my phone" sends the playing app's title + cover (optional notification access; cover served from the phone on port 12890) → panels show the thumbnail. Panel Share does the same (cover at panel :8766/art.jpg). Panel 0.7.5, Installer 0.4.1 (hands over the repair token).
- Share/Play-my-phone latency: senders read AriaCast's /stats and skip frames when more than 60 ms queue up on the server (its queue holds 2 s and never shrinks by itself) – Panel 0.7.4, Client 0.7.2. Clearer "sender still connected" (403) message: the AriaCast plugin has no heartbeat, a sender that vanished stays "connected" until the plugin is reloaded. Recommended: MA Snapcast built-in buffer 1000 → 400–500 ms.
- AJ Panel 0.7.3: UI scales with the screen (designed for 1024×600 dp, bigger screens such as the DSPPA scale up to 1.6×); rail items equal size/spacing and centred; Zigbee bridge logs bytes per HA session (first ASH bytes) to debug ZHA set-up retries.
- AJ Panel 0.7.2: floating **Share** button over other apps (YouTube etc.) – pick a group (one tap) or rooms without leaving the app; shows "● Sharing" with Change/Stop; drag to move; hidden on AJ Panel's own screen; setting `share_bubble`. Zigbee bridge: cleaner serial flags.

### 2026-11-17
- AJ Zigbee Survey v0.1.0 (D-022): USB-serial (CP210x/CH34x/CDC/FTDI), EZSP (ASH, legacy + extended frames) and ZNP clients with auto-detect + coordinator info, beacon/energy scans, floor plans (image/PDF) with heat map and router suggestions, Wi-Fi scan, ZHA + Zigbee2MQTT network health and test-device readings, PDF + JSON export. Protocol tests against simulated EZSP v7/v13 + ZNP sticks pass; CI builds the APK.
- Branding (D-021): logo icons for Panel 0.7.0, Client 0.7.0, Installer 0.4.0; brand colours; logo on login/overview screens, panel rail and idle screen. Assets in apps/branding (tools/make_branding.py).

### 2026-11-16
- In-app updates from GitHub Releases in Panel 0.6.1, Client 0.6.0, Installer 0.3.1; deploy_ajpanel downloads the newest release (FIX-032).
- Panel 0.6.0 / Installer 0.3.0: volume rule D-020, network scan + one-tap panel set-up, bulk update (GitHub or APK file), richer panel logs, Spotify switches (FIX-031).

### 2026-11-15
- Code review for the official-MA setup: log spam, unstable DSPPA player id, Judian share false positive, share grouping redirect fixed (Panel 0.5.3, Client 0.5.2; BUG-030…033).
- AJ Panel v0.5.2: Share fixed (AriaCast order, errors on screen, direct fallback); DSPPA is Android 8.1 → Share explains alternatives (BUG-028/FIX-028).
- Server: AJ Music Assistant HA add-on installable straight from GitHub (repository.yaml, official add-on settings incl. HA login/ingress, data move guide `server/ha-addon/README.md`).
- AJ Panel v0.5.1: the sharing panel plays too, in sync with the other rooms (share mode, BUG-026/FIX-026).
- AJ Panel v0.5.0: Share – YouTube/any app playing on a panel can be played in other rooms or a saved group (BUG-025/FIX-025).
- AJ Panel v0.4.1: Music page – browse/search the MA library and play on this room, its group or any saved group straight from the panel (no phone needed).
- AJ Panel v0.4.0: new Sonos-style UI and group handling (scenes + tick-to-group sheet, Join/Add on room cards, group volume, per-room volume).

### 2026-11-12
- AJ Panel v0.3.2: volume no longer jumps on M20/DSPPA (BUG-024/FIX-024 – vendor fades ignored, mute respected, fight guard).
- **AJ Audio Client v0.5.0**: Quick Settings tile → AirPlay-style picker (groups/rooms, move while playing, Stop); phone auto-muted while playing and restored on stop (self-check if a phone's capture follows the volume); consent prompt can be skipped per phone with `tools/phone_allow_capture.bat` (app-op PROJECT_MEDIA; SystemUI's MediaProjectionPermissionActivity grants immediately when `hasProjectionPermission` is true – checked in AOSP main).
- **Android Media output re-researched** (AOSP MediaRoute2ProviderService/MediaRoute2Info main branch, Samsung Audio Mirroring, androidx/media#3500): only Bluetooth, certified Google Cast and system-privileged providers (`MODIFY_AUDIO_ROUTING`) can appear; owner rejected Bluetooth → network solution = "Play my phone".
- **AJ Audio Client v0.4.0** (renamed from AJ Audio): "Play my phone" card + Quick Settings tile; native capture service streams to MA's AriaCast Receiver and selects it on the chosen room/group (FIX-023). CI patches the generated manifest (`tools/patch_client_manifest.py`).
- **AJ Audio Installer v0.2.0** (renamed from AJ Setup).
- D-018: Android "any app" path = capture → AriaCast (MA-native, live PCM) instead of HTTP AAC + play_media.

### 2026-11-11
- **AJ Setup v0.1 (installer app, Flutter, `apps/setup-flutter`)**: admin sign-in, overview (server, rooms online, needs attention, test sound everywhere), Rooms (rename = AirPlay name, AirPlay switch, max volume, delay trim, now-playing card, test sound, restart player, panel log, update panel app from GitHub release), Groups (create/rename/rooms/AirPlay/delete), Users & access (add, role, allowed rooms, password, delete, `panels` protected), Logs (checks, MA log, panel logs, one-tap full report – tokens scrubbed). CI builds AJ Audio + AJ Setup (APK + IPA) via a matrix. Not compiled locally (no Flutter here).
- **AJ Panel v0.3.1**: LAN API on port 8766 for AJ Setup (info, chime.wav, log, restart, settings, update via PackageInstaller); admin-only calls checked with MA `auth/me`. Deploy script grants REQUEST_INSTALL_PACKAGES.
- **AJ Panel v0.3.0 – new look built** (mockup → code): Home (clock, gradient + landscape, group tiles "play here or join", break banner, now-playing bar with volume), Now playing (chips, transport, THIS ROOM: volume, mute here, take a break, add rooms), Play this on… (groups + rooms), Take-a-break dialog (15 min/1 h/2 h/until 07:00/until my music stops/until group ends) with auto-rejoin (`Breaks`, D-016), old screen kept as Settings. Optional home-screen mode for DSPPA (`deploy_ajpanel.bat -asHome`). Not yet tested on a panel.
- AJ Panel v0.2.2: real panel volume synced with MA both ways (BUG-022 / FIX-022).
- UI research + revamp mockups (design canvas "AJ Audio UI Revamp": 5 panel screens, 5 installer screens, 1 client screen); spec in ui.md §C–E, R11–R14, D-015…D-017. `tools/panel_screenshots.bat` to capture more DSPPA/Judian screens.

### 2026-11-10
- Flutter app built by CI and running on the owner's Samsung; temporary grouping works (P8 leads M20 + smart). ▶ gave 500 (BUG-021). **Flutter v0.3**: Groups section (saved named groups via Sync group provider + temporary groups), "New group" sheet (name / save or temporary / rooms), change rooms, ungroup, delete, per-group AirPlay receiver switch, AirPlay on by default for new saved groups + "AirPlay for all groups" button, leave-group per room. Saving groups / AirPlay switch need an MA **admin** user (scope config.players.write).
- **First install (logs26):** AJ Panel installed on P8_EN (now **192.168.8.194**), M20_EN (.73), DSPPA (.46); all logged in as MA user `panels`, snapclient connected to 192.168.8.5:1704 (FLAC 48 kHz, oboe/AAudio; DSPPA resamples to 44.1 kHz). P8: Judian DLNA renderer found (127.0.0.1:1501). M20: own-IP fetch of the renderer description timed out → v0.2.1 fetches via 127.0.0.1. v0.2.1 also hides the per-second "No chunks available" idle lines. Not yet verified: sound + song shown while playing.
- AJ Panel confirmed running on P8_EN + M20_EN (new Snapcast-protocol players online in MA); old Snapcast-app players show as offline duplicates → `tools/remove_snapcast_app.bat` uninstalls the old app, then remove the grey players in MA.
- CI fix: android-java used `setup-android` + `${{ env.ANDROID_SDK_ROOT }}` (empty in env context) → now uses the runner's preinstalled SDK via `$ANDROID_HOME`; actions bumped to checkout/setup-java v5 (Node 24). Release-key signing added to both workflows; `tools/make_release_key.bat`.

### 2026-11-09
- Panels log in with a **built-in MA user** (e.g. `panels`), independent of the owner's Home Assistant login: deploy script asks username/password, panel keeps only a long-lived token (`.LOGIN` broadcast).
- AJ Panel v0.2: `DlnaMetaBridge` for Judian (JdLauncher/JdReceiver decompiled: launcher shows only jdmediarender's songs; DLNA push carries DIDL title/artist/cover). Silent MP3 server verified (valid 128 kbit/s, -91 dB). Deploy script: Judian = background mode, `-f 32` broadcasts, more logs (processes, audio tracks, media sessions).
- D-013: DSPPA → AJ Panel is the UI; Judian → keep vendor UI, AJ Panel only plays + feeds the song to the vendor player.
- Built **AJ Panel v0.1** (com.ajnetwork.ajpanel, min SDK 26, bundles snapclient 0.29 armv7+arm64): supervised player, MA poll 1 s, overlay card/chip, full screen, MediaSession, Pause here/Leave group/volume, adb CONFIG broadcast, boot start. NowPlaying logic tested against a mock MA server.
- `tools/deploy_ajpanel.bat` (install, overlay permission, stop Snapcast app, configure, collect logs26) and `tools/build_java_apk.sh` (all three Java apps build).
- **ajsnap** fork created (domain ajsnap, buffer 600 / chunk 20 defaults, `ajsnap/now_playing`, `ajsnap/panels`), `server/docker`, `server/ha-addon`, `install_ajsnap.sh`.
- Flutter app skeleton (sign-in, rooms, group/ungroup, volume, mute, transport, user badge) + CI workflows.
- Local git repo initialised.
- Decisions D-007 (Flutter, no App Store), D-008 (dual Docker + HA add-on from one patch set), D-009 (MA built-in user access: `player_filter`, queue `userid`).
- Found in MA source: `controllers/webserver/helpers/auth_middleware.py: has_player_access()` and `auth.py` user `player_filter`; `player_queues` stores `userid`.
- Researched Open Screen / Google Cast / Android Output Switcher → only Google Cast or Bluetooth appear system-wide (BUG-017 WONTFIX).
- Built **AJ Audio v0.1** (Android): discovery, login, rooms, grouping, volume, "play my phone" (capture → AAC live stream → MA play_media).
- Read MA server API (307 commands) from the live server (`logs25\commands.json`).
- Cloned MA server source (commit efe0496…, 2026-11-09): `snapcast` provider manifest `"stage": "unmaintained"`; `ariacast_receiver` plugin exists (alpha).
- Created AJ-Audio-System folder + docs (goal, agent, process, progress, bug, bug_fix, troubleshoot, ui).

### 2026-11-08
- iPhone AirPlay → MA group works after disabling duplicate players (FIX-011).
- Found panels on Pi Wi-Fi .6 → moved to Ethernet .5 (FIX-009); no-sound fixed by clean player restart (FIX-010).
- MA crash on port 8097 traced to an AJ Netweb add-on (BUG-008).

### 2026-11-03 → 11-05
- ControlX Bridge v1.0–v2.0 (Control X ↔ YJY player, 4 zones; v2.0 adds own group server + DLNA "All Rooms", verified against official snapclient).
- Music Assistant chosen (D-001); panels joined MA's built-in snapserver.

### 2026-11-01 → 11-02
- Panel inventory (Judian P8, DSPPA DM938T, DM858 backup); AirPlay Server patched (FIX-001); Snapcast app installed; DM858 app ported (FIX-004).

- **D-022 (2026-11-17)** Zigbee: test Home Assistant ZHA on the X8 through an AJ Panel serial→TCP bridge (EZSP v7 radio, no root, no reflash). Off by default; `tools\zigbee_test.bat` backs up the Tuya files and the radio network first and can undo everything (`-off`). Zigbee2MQTT not possible without reflashing (needs EZSP v8/v13+).
