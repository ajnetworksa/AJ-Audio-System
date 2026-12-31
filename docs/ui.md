# ui.md — Screens and behaviour

Design language: dark background, large touch targets (panel screens are 1024×600 / 1280×800 at 160 dpi, used from a wall), accent blue `#40A0FF`, text white/grey. Arabic + English (RTL-ready layouts).

---

## A. Phone app — "AJ Audio" (Android now, iOS later)

### A1. First run / login
- Server address starts **empty** (no built-in address since client 0.9.0). **Find the server on this network** searches the
  phone's Wi-Fi subnet for Music Assistant (port 8095, `/info` or its web page) and fills the field; several found = pick one;
  none = message "check the home Wi-Fi, or type the address".
- Username + password (MA user). Token stored; long-press server line = log out.
- Later (R6): only rooms/groups the user is allowed to use are shown.

### A2. Rooms (home screen)
- One **card per panel**: name, state + title, "in <leader>'s group" / "group of N", volume slider (group volume if leader of a group).
- Tick rooms → **Group ticked** (first ticked = leader) / **Ungroup ticked**.
- Transport: ⏮ ⏯ ⏭ ⏹ for the ticked leader.

### A3. Play my phone
- Big button **"Play my phone's audio on …"** → Android capture prompt → plays whatever the phone plays on the ticked room/group.
- Ongoing notification "Playing phone audio on <room>" with **Stop**.
- Planned: Quick Settings tile "Play to <last room>" (one tap).

### A3b. Groups (v0.3)
- Home = **GROUPS** (saved groups with name + temporary groups) above **ROOMS**.
- **New group** button: name, "Save with a name" (saved = permanent Sync group + its own AirPlay receiver "<name> | Music Assistant") or temporary (until ungroup), tick rooms.
- Group card: members, now playing, played by, ⏮ ⏯ ⏭ ⏹, group volume, AirPlay switch (saved), menu: change rooms / ungroup / delete.
- Room card: now playing, "in <group>", leave group, mute, volume.
- ▶ on an empty group explains how to start music (BUG-021).

### A4. Planned (v0.2+)
- Saved groups (create_group_player) shown as "Scenes": *Whole House*, *Ground floor*…
- Now-playing bar with artwork; per-room mute.
- User badge on each room ("Ahmed is playing").
- iOS: same screens; "play my phone" = system AirPlay picker to "<group> | Music Assistant".

---

## B. Panel app — "AJ Panel" (one APK for all panels)

### B1. Background (always)
- Embedded sync player (Snapcast-compatible) connected to the server; starts at boot; reconnects automatically.
- Control X bridge (YJY panels) kept.

### B2. Now-playing overlay (when this panel is playing from the server)
```
┌──────────────────────────────────────────────┐
│ [art]  Song title                             │
│        Artist · in group "Whole House" (3)    │
│        ▶ played by  Ahmed (phone)             │
│   ⏸ Pause here     ⏏ Leave group     🔊 ▬▬▬○  │
└──────────────────────────────────────────────┘
```
- Shows title, artist, artwork, group name & size, **user who started it** (MA queue/`user`).
- **Pause here** = mute/stop only this panel (others keep playing). **Leave group** = remove this panel from the group.
- Collapses to a small floating chip after 10 s; tap to expand. Hidden when nothing plays.
- Permission-aware (R6): if the local user isn't allowed, buttons are hidden/disabled.

### B2b. Implemented in v0.1
- Card bottom-centre (max 760 dp), chip bottom-right; card re-opens for 10 s on new song / new group / new user, not on volume changes.
- Full-screen app view: art left, status + settings + log right. Media notification + MediaSession for launcher widgets / lock screen.
- Saved-group (static) members: "Leave group" only mutes this panel.

### B3. Settings screen (long-press chip, or app icon)
- Server address (auto via mDNS), panel name, zone count (YJY), output stream, buffer/latency, logs export.

---

# v2 redesign (2026-11-11) – mockups: "AJ Audio UI Revamp" design canvas (claude.ai, private to the owner)

Research: Sonos (rooms list with now-playing, "group" sheet with ticks, one home screen), WiiM Home (persistent named groups), in-wall keypads/touchpads (trivum, Russound, Powersoft WM touch: big targets, one zone focus), installer tools (Control4 Composer Express, BluOS configuration utility). Panel look follows the **DSPPA DM938T home** the owner likes: big clock top-left, calm landscape background, icon rail on the right, one now-playing bar at the bottom.

## C. Panel app v1 (AJ Panel)
- **Home**: clock + date + room name; tiles "PLAY HERE OR JOIN": saved groups (state, "you are in this group"), "This room only" (Bluetooth/AirPlay name); now-playing bar (art, title, artist · group (n) · played by, ⏮ ⏯ ⏭, volume).
- **Now playing**: big art, group chip + source chip, played by, progress, transport for the group; box **THIS ROOM**: room volume, *Mute here*, *Take a break from group…*, *Add rooms…*.
- **Take a break** (never permanent): 15 min · 1 h · 2 h · until 07:00 · until I stop my own music (rejoin 5 min after it ends) · until the group's music ends. Option "quiet while away" (else Bluetooth/AirPlay may play here). Other rooms keep playing.
- **Away banner**: "On a break from Whole House · back in 42 min" with *+30 min* and *Rejoin now*; tiles for Bluetooth, AirPlay, sleep timer.
- **Play this on…**: whatever plays on this panel (e.g. AirPlay to the room) can be moved to a group or extra rooms without restarting the song; busy groups show who is using them; rooms on a break / offline are marked.
- Judian panels keep their own UI; only the break/rejoin logic and the song bridge run there.

## F. Panel app v2 (AJ Panel 0.4, D-019) – replaces §C
Sonos-like music player, calm near-black, no gradients/emoji; vector icons drawn in code; the album art (blurred, darkened) is the only colour.
- **Rail** (left): clock · *Playing* · *Rooms* · *Settings*.
- **Playing**: big cover; zone chip ("Living Room · 3 rooms" → Group sheet); title / artist · album / played by · source; thin progress; ⏮ ⏯ ⏭; **group volume** when grouped (room volume otherwise), speaker icon = mute this room; *Group rooms*, *Take a break*. Idle: big clock + date, "Nothing playing in <room>", up to 3 "Playing in other rooms" rows with **Join**.
- **Rooms**: *Scenes* row (Everywhere + saved MA groups; tap = join it, or send my music there when it is idle) and *All rooms* cards per zone (cover, name, song, live bars, "This room"/"3 rooms together") with **Join** (it plays), **Add** (idle → joins my music), **Group** (my zone).
- **Group sheet** (right side): scene shortcuts (Only this room / Everywhere / saved groups), tick list of rooms, per-room volume for rooms already playing together, *Take a break*, *Play in N rooms*.
- **Break** dialog unchanged in logic, restyled.
- **Share** (v0.5.0; v0.6.3: no permanent button any more – only offered when another app plays, to avoid confusion with Group): when another app (YouTube …) plays on the panel the Playing screen offers *Share*; sheet "Play this panel in…" = one saved group or ticked rooms; status banner with *Change* / *Stop*.
- **Music** (v0.4.1, rail): search box + tabs Recent · Playlists · Albums · Artists · Radio · Songs (favourite songs, else newest) from the MA library; tap = play now. **Play on** picker: where this room plays now (default), only this room, or any saved group – so a group can be started from the wall without a phone. Idle Playing screen has *Browse music*.

## H. Branding (D-021, 2026-11-17)
- **Logo**: AJ Network Solutions mark (green buildings + Wi-Fi arcs). App icon = mark on a navy rounded tile (Android adaptive icon: navy background + mark foreground; iOS: same, no transparency).
- **Colours**: background navy #0A0F1A, cards #141B29 / #1F2738, primary = logo green #6BBC46 (gradient to #418331), text on green = navy #0B1220, live/playing = #7FD45A.
- **Panel**: logo above the clock in the rail, selected rail item green, play button / primary buttons / slider fill green, idle screen shows "AJ NETWORK SOLUTIONS" with the mark.
- **Installer**: logo + "AJ NETWORK SOLUTIONS" on sign-in (large) and overview (small), green buttons/switches, navy→green backdrop, logo while loading.
- **Client**: sign-in page with logo, app bar = mark + "AJ Audio", green accents.
- Source logo stays in `/branding/` (not in git); `python3 tools/make_branding.py branding/company_logo.png` rebuilds `apps/branding/` (mark, icons, Android res); CI copies the icons into the Flutter apps.

## G. Installer additions (0.3.0)
- **Find & set up panels**: scan list (dot = state, name, IP · version · Android · model, server line), tap = room name + Connect, bottom button "Connect all N to this server", log icon per panel; section for Android devices without AJ Panel.
- **Update panels**: "What to install" (Newest release / APK file on this phone), panel tick list with versions and per-panel result, "Update N panels".
- Rooms/Groups: "Show in Spotify" switch next to AirPlay.

## D. Installer app (new: "AJ Setup")
For installers only; clients use AirPlay/Bluetooth to named groups (no app).
- Sign in once with an MA **admin**; site overview: server OK, panels online, "needs attention" list.
- Sign-in page (0.8.0): server address starts empty; **Find the server on this network** fills it (same search as the client app).
  Below: **Only updating panels? → Update panels without signing in** – the Update panels page without a Music Assistant
  sign-in: finds the panels on this Wi-Fi, shows each version against the newest GitHub release and installs over the
  network debug port (adb, "Allow debugging?" once per phone). No automatic-update schedule and no fallback through AJ Panel
  there (both need an admin).
- **Rooms & panels**: rename (also AirPlay name), model/IP/app version/Wi-Fi quality, AirPlay receiver, show card on panel, max volume, delay trim, test sound, restart player, get panel log, update app.
- **Groups**: name, rooms, AirPlay receiver, "rooms may take a break (max …)", start volume.
- **Users & access**: MA users with allowed rooms/groups (`player_filter`), "may pause other people's music", guest join codes; protect the `panels` user.
- **Logs & diagnostics**: one-tap full report (MA log + diagnostics + every panel log + ping check, no secrets), per-source view/share, live checks.

## E. Client app (AJ Audio Client 0.8, O16)
- Tabs **Playing · Music · Groups · Rooms**; gear = settings (my room, "Offer to play in my room", stop after 2 min of
  silence, YouTube Music / Spotify Connect status, sign out).
- **Playing**: *My room* card first (cover, song, play/pause/next, volume, mute, leave group, Change room; the room is found
  from the panel this user is signed in on until picked), then what plays elsewhere, then *Play my phone* (default target = my room).
- **Music**: search box ("Search, or paste a YouTube link", Paste button), chip *Play on <room>* (any room or group), tabs
  Songs · My playlists · Albums · Artists · Radio · Recent; ▶ = play now, + = add to my playlist / new playlist (mine or
  shared), long press = Play now / Play next / Add to queue; albums, artists, playlists open with Back + Play all.
- **Shared links (Android)**: YouTube → Share → *AJ Audio Client* → "Play this YouTube link on" picker.
- **Offers (Android)**: another app starts playing → notification "Play in <my room>?" with *Play in <room>*, *Other room…*,
  *Not now*; Spotify: "Play Spotify in <room>" (Spotify Connect) + *Open Spotify*.

## I. AJ Zigbee Survey (phone, D-022)
Tabs at the bottom: **Coordinator · Survey · Network · Report**; AJ navy/green.
- **Coordinator**: *Connect stick* → info rows (protocol, firmware, IEEE, board, USB chip, speed, ZHA/Z2M suitability); *Quick scan here* → networks heard (name from HA, channel, PAN, dBm/LQI, nodes) with *Survey this*, channel-noise bars; "good to know" box (read-only, HA network offline while unplugged); log.
- **Survey**: site button (new / rename + customer + notes / delete / open) and floor button (add / plan image or PDF / width-area-walls / rename / delete); chips Wi-Fi scan · Noise · Heat map · Targets; plan with pinch-zoom; tap = measure here → spot dialog (coverage per target, networks heard, test device, quietest channel, Wi-Fi; Measure again / Note / Delete); long-press = mark coordinator / existing router; summary line with ★ suggestions.
- **Network**: ZHA (HA address + long-lived token), Zigbee2MQTT (frontend address + optional token, up to 3), network cards (channel, PAN, coordinator, channel use, health lines, *Survey this network*, *Network map* for Z2M, device list weakest first → tap = test device).
- **Report**: summary + advice preview, *Save PDF report…*, *Share*, *Export survey data (JSON)*.

## J. Cameras, door station, bell (AJ Panel 0.10 / 0.11, 2026-12-01)
- **Rail:** Home · Rooms · Scenes · Climate · Music · **Cameras** (only with cameras for this panel) · **Door** (door station or intercom) · Security · Apps · Settings. Items shrink so up to 9 pages fit.
- **Cameras page:** grid of stills (10 s refresh, name at the bottom); tap = full screen live (MJPEG), ✕ or Back closes. A room page shows that room's cameras first (double width).
- **Ring popup (CallActivity):** full screen over any app: bell + "<station> is at the door", time / "Answered by …", big picture (live camera or ring snapshot), buttons: **Open <door>** (green, one per allowed door, owner PIN), **Close**. 0.11 adds **Answer** (talk) and **Hang up**. Two-tone ring every 2.5 s for up to 30 s.
- **Door page:** DOORS (Open buttons + result line), LAST VISITORS (snapshot cards "station · 5 min ago"); 0.11: PANELS (other panels, Call).
- **Bell chip** (header, right): count of unread (accent) – sheet: alarms first, then HA notifications and doorbell rings, newest first, "Mark all read".

## K. Compact layout – 4" panels (AJ Panel 0.12, 2026-12-06)
- Screens under 600 dp (Sznaner 4": 480×480 @160 dpi): header (title, bell, menu) · page · **bottom bar** (icons + short labels, Settings last, scrolls sideways with many pages). No owner line / status text in the header.
- Home: clock + weather card (wide form), now playing, then tiles 2 per row (140 high), energy full width.
- Rooms / room / scenes / climate / security: 2 columns, tiles 150 high; cameras 1 per row; apps 3 per row; sheets nearly full width.
- Ring popup: smaller title, Open / Answer / Close two per row under the picture.
- Music screen: 0.8 scale, bottom bar, one song per line.

## V. Standby screen with an own file (AJ Panel 0.20.0, D-032)
- **Settings → Look & screen → Standby screen:** Choose a file (Android's file picker, also a USB stick) · Preview · Remove = only the clock ·
  small clock in the corner · "Play for" minutes (default 30, 0 = non-stop for a show room). **No file = the clock as before.**
- Video (MP4 H.264, up to 1920×1080, silent, loops), GIF, PNG/JPG: a logo (plain or transparent background) is shown whole and breathes gently, a
  photo fills the screen with a slow zoom. Best size = the panel's own: 1280×800 (P8/X8/S10A), 480×480 (4"), 1024×600 (DSPPA), 1440×720 (px30).
- 22:00–06:00 always the dim clock (with the night security view). A file the panel can't play → clock. Copied into the app (max 200 MB), works offline.
- From the PC: `tools\panel_standby.bat -panels <ip,ip> -folder <folder>` picks the file by screen size; `-file`, `-minutes 0`, `-noClock`, `-clear`.

## U. AJ-only mode: the panel looks like our own (AJ Panel 0.19.0, D-031)
- **One script:** `tools\panel_aj_only.bat -panels <ip>` (read only) → `-apply` (update, vendor apps off, home, lock, restart, check) → `-off` (undo).
- AJ Panel = fixed home screen; Android's swipe-down closed (device owner; else the panel's own adb, sent again at every start); lock screen off (device owner).
- **Our swipe-down** (top edge, dashboard + music screen): time, network, volume, brightness, Screen off, Settings (owner PIN).
- **Settings → Panel** (installer PIN): Wi-Fi, Bluetooth, date & time, all Android settings (stock pages), AJ-only mode on/off.
- Apps page hides every app that came with the panel (YouTube / Chrome stay; Show hidden apps → Show app brings one back).
- Not possible without the maker's firmware: boot logo / boot animation. Stock Wi-Fi/Bluetooth pages keep Android's look (own pages = later).

## T. IP speaker of a room (AJ Panel 0.18.0, INTEGRATION C18)
- **Settings → Speaker** (only after the installer PIN, like Zigbee radio): "Plays on", the list of network speakers Music Assistant
  sees (AirPlay / Google Cast …, no panels), tap = pair, **Unpair – use the panel's own amplifier**.
- A paired panel **is** the remote of that speaker: player, volume, now playing, Break and Share act on it. The Music page has no
  "Play on" choice – it always plays on the paired speaker; the pill opens **Group rooms** instead.
- Group sheet: speakers of another kind (panel amplifier ↔ IP speaker) are grey: "Other kind of speaker – cannot play in sync".
- Sound of the panel itself (Bluetooth, YouTube on the panel): Rooms → "Play on this room's speaker" (Android 10+ panels).
- Speaker offline: "Speaker “Majlis” is not reachable (power / network?)". Pairing with a group of speakers is not possible yet.

## S. Simple music player (AJ Panel 0.17.2, owner's choice 2026-12-16)
- While music plays, the Music screen's "Playing" page is the simple player the owner liked on the Judian panels: blurred cover
  as background, a soft **pill card** with the **round cover** (ring) on the left, "Song   Artist" on one line, **⏮ ⏯ ⏭** (play/pause
  as an outlined circle), progress bar with elapsed / total time.
- Top: the room chip (tap = Group sheet) and "Volume NN" (or Muted). Banners (update, sharing, server problems) under it.
- **Bottom row: Vol− · ♫ Music · Rooms · Vol+** (steps of 5 for this room). Music = library page; Rooms = Group sheet with per-room
  volumes, saved groups and Take a break. The whole-group slider and the Break pill are no longer on the main screen.
- Nothing playing: the previous idle screen stays (big clock, "Playing in other rooms" with Join, Browse/Group).
- 4" panels (height < 520 dp): smaller card, buttons and text.
- **0.17.3: also for other apps on this panel** (Bluetooth, YouTube, the vendor player …) while Music Assistant plays nothing
  here: their cover, title, progress; ⏮ ⏯ ⏭ control that app (media session, needs the notification listener the deploy
  script allows); Vol−/+ = the panel's own speaker; **Rooms** = Share to other rooms. Stays while that app is paused.

## R. Zigbee radio – installer only (AJ Panel 0.17.1, Installer 0.7.0)
- **Panel:** Settings → **Zigbee radio** – the row exists only for 15 min after the **installer PIN** was typed (≡ or the gear);
  the owner PIN never shows it. Shows **Radio**: Router / Coordinator – used by <HA address> / Coordinator firmware (nothing
  connected) / Bridge off, and for a router its **Network** (`network status`: joined, channel, PAN). Buttons: Check again ·
  **Leave network – join a new coordinator** (confirm dialog) · Search for an open network now. Note: firmware changes are a PC job.
- **AJ Installer:** Rooms → panel → **Zigbee radio** – same information and buttons (needs the Music Assistant admin token like
  every installer action), through the panel's admin endpoint `/api/zigbee` (C1).
- Commands only reach the radio while no Home Assistant / Zigbee2MQTT client is connected (a coordinator in use is never touched).

## Q. Dimmer card, colour lights, cameras (AJ Panel 0.16.0)
- **Dimmer card:** a vertical brightness bar at the end of the card – drag up/down (sent while dragging, every ~0.35 s), tap
  the rest of the card = on/off. Start side: name, "Dimmer" / "Colour light", bulb in the light's colour with a glow, big %.
  The bar fills with the light's colour (colour lights) or warm yellow.
- **Light sheet (long press):** brightness as before; colour lights get a COLOUR rainbow bar + 8 quick colours; lights with
  colour temperature get WHITE warm ↔ cool (kelvin range from the light).
- **Cameras:** pictures load faster (resized by HA), last picture shown at once, live view without lag.

## P. Edit mode, Home cards, night security view (AJ Panel 0.15.0)
- **≡ (header) → owner PIN →** sheet "This panel": **Edit Home** · **Hidden on this panel** · Settings, tip "long-press a tile or a room card".
- **Edit Home:** "Energy card: On/Off" (the energy card is **off by default** now), HOME TILES list (▲ ▼ ✕ per tile),
  **+ Add a tile** (all tiles by room + scenes), **Automatic** (back to the room's own tiles).
- **Long press a tile** → its sheet has **✎ Edit** (PIN). On Home: ★ Remove from Home, ◀ Earlier / Later ▶ (no hide – it only leaves
  Home, the device stays in its room). On a room / Scenes page: ☆ Add to Home / ★ Remove from Home, Hide everywhere on this panel, ◀ Earlier / Later ▶
- **Garage doors, gates and curtains (0.17):** the card picture follows the cover's look – **roll-up shutter** (slats come down over
  the opening) or **sliding gate** (barred gate slides behind the post) for garage doors/gates, **curtain** (two halves open
  sideways) or **blind** (rolls up/down) for curtains. Automatic from HA's device class and the name (garage → shutter, gate →
  sliding, blind/shade/roller → blind, curtain → curtain); the owner changes it per tile: long press → ✎ Edit → **Look** (key `styles`).
  (order on the page it was opened from: Home, Scenes, or its room). **Long press a room card** (PIN): Earlier / Later, Hide.
- **Hidden on this panel:** hidden rooms and tiles with **Show**.
- Everything is stored per panel in HA (C6 keys `favs`, `hide`, `rooms_hide`, `rooms_order`, `order`, `scenes_order`, `home_energy`).
- **Night security view** (Settings → Look & screen, on by default): at night (22–06) the dimmed screensaver gets a red glow
  round the edge and "⚠ <door> · Open (+n)" while a door/window is open or a smoke/gas/leak alarm is on (stronger red for alarms).
- **Room temperature** on room cards and headers: the temperature sensor, else what the room's AC/heater measures.

## O. Dashboard pages reworked (AJ Panel 0.14.0, owner's photos 2026-12-10)
- **Rooms:** each room card: name + temperature, a status line (lights on, AC on, doors open, motion; red card on smoke/leak),
  count chips at the bottom (💡 2/6, ❄ on/off, curtains open/closed, doors ✓/n) and a **lights switch** at the bottom end:
  all lights of the room on/off in one tap (lights only – plugs, AC, fans untouched). Tap anywhere else = the room.
- **Scenes:** only scenes/scripts that belong to a room (whole home or this room), plus ones with the HA label **"AJ show"**
  (`aj_show`) for scenes without a room; automations never. Later: Room Access "Scenes" column (O19, add-ons chat).
- **Security:** alarm bar on top (shield, state, Arm away / Arm home / Night / Disarm – only what the alarm supports; code
  pad when HA wants a code, else owner PIN); without an alarm: "All quiet" / "n open" + "No alarm system". Then **ALERTS**
  (open doors/windows, smoke, gas, leak), **LOCKS**, **AREAS** (one line per room: doors x/y, motion, smoke OK, ✓/⚠; tap =
  its sensors). Garage doors and gate relays moved to the Door page.
- **Door:** **GATES** (garage doors, gate relays), **DOOR STATION** (a picture of each station, refreshed every 5 s; tap = full
  screen live picture + **Talk** + Open buttons, closes after 3 min; a ring turns it into the normal ring popup), doors, last
  visitors, panels.
- **Apps:** vendor/system apps hidden by default (Factory Test, Upgrade, JdSmart, jdSkin, BMLauncher, Apps, Smart gateway,
  Smart Access, AIS, ControlX Bridge, AirPlay Server, family album). Chip "Show hidden apps (n)" (owner PIN) shows them faded.
  Long press an app: Open · Hide/Show · App info · Uninstall (not for system apps) – all but Open behind the owner PIN.
- **Settings:** back button = drawn arrow, centred (BUG-044).

## N. Settings (AJ Panel 0.13.2)
- Header: ‹ back · Settings · "AJ Panel <version>". Sections: **Status** (Music, Home Assistant, sync player, signed in as, music
  server, player id – live) · **Sign in** · **Home Assistant** (address, advanced token, this panel's room, dashboard as start
  screen) · **Look & screen** (look, language, owner name EN/AR + show, screensaver) · **PINs** · **Music** (server, panel name,
  latency, sync player, panel volume, OpenSL, floating card, Judian song, overlay permission) · **Updates** · **Diagnostics** (log).
- Wide screens: section list left (selected = accent tint), section right. 4" / narrow: list first, tap opens the section, ‹ back.
- Labels above every field, switches, one Save button per section (accent). Not signed in → opens on Sign in.

## M. YouTube (AJ Panel 0.13, C16)
- Share target **"Play in my rooms"** (YouTube app → Share): plays the link where this room plays now, toast, Playing screen.
- Music search: a pasted YouTube link plays right away. **▶ YouTube** pill after the tabs (only when the panel has the
  YouTube app) opens it with the hint "In YouTube: Share → Play in my rooms".
- YouTube Music results show "· YouTube" under the name.

## L. Music library (AJ Panel 0.12)
- Tabs **Songs** (favourites, else newest) · **My playlists** · Albums · Artists · Radio · Recent.
- **+** on every song: "Add to playlist" sheet (my + shared playlists) and **New playlist** (name, "Shared with everyone").
- My playlists: "New playlist" button, tiles (Mine / Shared); tap = its songs with Back and **Play all**.
- Only the signed-in user's playlists (`… (@user)`) and shared ones (`… (@all)`) are shown (INTEGRATION C15).

## S. No fixed server address (AJ Panel 0.23.0, Installer 0.8.0, client 0.9.0)
- **AJ Panel → Settings → Music:** address field empty on a new panel (hint "e.g. 192.168.1.10 – or tap Find"), button
  **Find the music server on this network** (searching… → fills the field; several → list; none → message), then
  **Save & connect** as before. Status line while empty: "Music server not set – Settings → Music → Find, or use the Installer app".
  Panels that were already signed in keep their address (old default saved once).

## T. Same logic as the AJ Netweb dashboard (AJ Panel 0.24.0) – rules: `standards/DASHBOARD-RULES.md`
- **Rooms:** the user's own room first, then the owner's order, then floor by floor. A room with sensors only has a card; its page shows
  temperature, humidity and one card with doors / motion / alarms.
- **In a room:** doors & locks, lights, AC, fans, curtains, switches, vacuum, alarm, valves, scenes, scripts (the owner's order still wins).
- What the AJ Netweb Studio hides is hidden on the panel too; smoke, gas, leak and tamper alarms always show in the header.
- **Door page, smart stations:** picture labelled "Last visitor" / "آخر زائر" (not refreshed); tap = live view + talk. Other stations unchanged.
