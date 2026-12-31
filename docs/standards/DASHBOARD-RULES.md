# AJ Dashboard Logic Standard (DLS) – version 4, 2026-12-31

**One set of rules for every screen that shows a home.** It applies to:

| # | Implementation | Code | Used on |
|---|---|---|---|
| 1 | AJ Netweb dashboard (master) | `aj-netweb-addon/ajnetweb-ui` – `src/core/model.js`, `src/strategy/dashboard.js` (+ Python discovery `ajnetweb_dashboard/discovery.py`) | phones and PCs in the Home Assistant app, kiosk tablets |
| 2 | AJ Panel | `aj-audio/apps/panel` – `Dash.java` (+ `HomeActivity`, `CallActivity`) | wall panels |
| 3 | AJ phone app (future home control) | `aj-audio/apps/phone-flutter` (Dart) | phones – **must implement this file before it shows any device** |

This file is kept **identical** in `aj-audio/docs/standards/` and `aj-netweb-addon/docs/standards/` (the "check" compares
them). The data formats it relies on are the contracts in `INTEGRATION.md` (C2 Room Access, C3 kinds, C4 rooms, C9
words, C12 cameras, C13 door station, C14 bell, C15/C16 music). **INTEGRATION.md wins for formats, this file wins for
behaviour**; if they disagree, fix the other one in the same piece of work.

---

## 0. The one rule

> Same Home Assistant + same HA user ⇒ the **same rooms, devices, names, order, scenes, cameras, doors and alerts** on
> every screen. Screens may differ only in **layout and size**, and in the per-screen owner changes of §9.

When an implementation cannot follow a rule yet, the difference is listed in §12 with the chat that fixes it. Nothing
else may differ.

## 1. Who is looking

1. **User** = the HA user signed in on that screen. A wall panel always uses its **own non-admin HA user** (C5); a phone
   uses the person's own user. Never share one user between a panel and a person.
2. **Admin** = HA owner or member of `system-admin`. Admins skip §4.1–§4.4 (they see the whole home and every feature).
   §2 (what can appear at all) still applies to admins.

## 2. Which entities can appear at all – filter, in this order

An entity is **dropped** when any of these is true:

1. it has no state, or its registry entry is `hidden` or `disabled`;
2. it has an `entity_category` (exception: a battery `sensor` may feed battery lists, never a tile);
3. its platform is one we never show: `music_assistant`, `snapcast`, `dlna_dmr`, `cast`, `hassio`, `backup`, `sun`,
   `updater`, `hacs`, `mobile_app`, `person`, `zone` (media players are shown on the Music page, not as tiles);
4. its id or name contains a **NOISE** word, or a Zigbee address (`0x` + 8 or more hex digits);
5. it is an AJ Panel player (id contains `ajpanel`) – panels are rooms, not devices;
6. it carries the HA label **`aj_hide`** on the entity, its device **or** its area (applies to admins too);
7. it is in the Studio option `exclude_entities`, or its area is in `hidden_areas` (§12 D9 until the panel reads them);
8. it is an Intercom helper the user may not press (§4.4 `door_station` / `open_doors`).

`weather.*`, `person.*`, `update.*` are house information (header, weather card), never room tiles.

## 3. The kind of each entity

Master: `classify()` in `model.js`. Word lists **ACCESS_WORDS, LIGHT_WORDS, NOISE are exactly the lists in model.js**;
Dash.java and discovery.py hold identical copies. "Word" = the text appears in `"<entity id> <name>"`, lower case.

| HA entity | Group (model.js) | Panel tile | Rule |
|---|---|---|---|
| `light.*` | lights | `light`, or `dimmer` when it has brightness or a colour mode other than `onoff` | |
| `lock.*` | access | `lock` | |
| `cover.*` with device_class `gate`/`garage`, or the word gate/garage | access | `gate` (Open / Stop / Close) | |
| other `cover.*` | covers | `cover` | look (shutter, slide, curtain, blind) is a style, not a kind |
| `switch.*` / `button.*` with an ACCESS word | access | `gate` (button = OPEN push) | |
| other `button.*` | – | – | never shown |
| `switch.*` with a LIGHT word, device_class not `outlet` | lights | `light` | |
| other `switch.*` | switches | `switch` | |
| `climate.*` | climates | `climate` | |
| `water_heater.*` | climates | `heater` | |
| `humidifier.*` | climates | `fan` tile | |
| `fan.*` | fans | `fan` | |
| `vacuum.*`, `lawn_mower.*` | vacuums | `vacuum` | |
| `alarm_control_panel.*` | alarms | `alarm` | |
| `valve.*` | valves | `valve` | |
| `scene.*` / `script.*` | scenes / scripts | `scene` / `script` | scripts with input fields are never shown |
| `media_player.*` | media | – | Music page only |
| `camera.*` | cameras | – | Cameras page, room cameras (§8) |
| `sensor.*` temperature / humidity | temperature / humidity | room header | |
| `sensor.*` CO₂, PM2.5, PM10, AQI, VOC | air | – | not on the panel yet |
| `sensor.*` power / energy | power | – | energy card |
| `binary_sensor.*` door, window, garage_door, opening | openings | Security page | |
| `binary_sensor.*` motion, occupancy, presence | motion | Security page | |
| `binary_sensor.*` smoke, gas, carbon_monoxide, moisture, safety, tamper | safety | header alert + Security | always visible, §4.5 |
| `input_boolean`, `input_button`, anything else | – | – | **not shown** (§12 D2) |

## 4. What this user may see

### 4.1 Room Access (C2) – the main rule
- Read `sensor.ajnetweb_room_access` → `attributes.users`. Find the user by **HA user id**, else by **display name**
  (case-insensitive). Not listed, sensor missing, or admin → **whole home**.
- `areas` missing or empty → whole home. `areas` = list → only those rooms; ids of areas that no longer exist are
  dropped. `home` = the room the screen opens on (and lists first, §5).
- A restricted user never sees the room **"General"** (things without an area).
- The Studio option `room_access` is merged under the sensor (the sensor wins).

### 4.2 Label allow-list
- When the label **`aj_<user slug>`** (e.g. `aj_kitchen` for user "kitchen") is used anywhere in HA, that user's screens
  show **only** things carrying it or **`aj_all`** (on the entity, device or area). Not used anywhere → no effect.

### 4.3 Order of the checks
§2 → §4.1 rooms → §4.2 labels → §4.4 features. Each step can only hide more, never show again what an earlier step hid
(exceptions: §4.4 `cameras: all|[list]` and `scenes: all|[list]` may reach outside the allowed rooms, and §4.5).

### 4.4 Features (C2 addition) – a missing key = the default in brackets
| Key | Values | Meaning |
|---|---|---|
| `cameras` | `rooms` (default) / `all` / `none` / `[camera ids]` | cameras of the allowed rooms / every camera / none / exactly these |
| `door_station` | `true` (default) / `false` | doorbell popup, door page, door pictures, answer/hang-up helpers |
| `open_doors` | `[1, 2]` (default: every named door) / `[]` | which Open buttons appear (owner PIN on shared screens) |
| `intercom` | `true` (default) / `false` | room-to-room calls (panel); nothing on the dashboard |
| `notifications` | `rooms` (default) / `all` / `none` | bell: notifications of the allowed rooms + whole-home alarms / all / no bell |
| `scenes` | `rooms` (default) / `all` / `[scene/script ids]` | scenes + scripts of the allowed rooms and those labelled `aj_show` / every scene and script / exactly these |

### 4.5 Always visible
Safety alarms (group `safety`: smoke, gas, CO, leak, tamper) show to every user on every screen as a header alert,
whatever the rooms or labels say.

### 4.6 What this is not
These rules **hide** things on screens. Home Assistant does not stop a normal user from switching a hidden entity
(enforced passes are open item O2). Door opening from panels is checked by the Intercom add-on itself (C13).

## 5. Rooms
- Room = HA area. An entity's room = its own area, else its device's area, else **"General"** / **"عام"**.
- **Order** (one comparison, first rule that decides wins):
  1. the user's `home` room first (§4.1);
  2. the screen owner's order (panel `rooms_order`, dashboard `room_order`), listed rooms first in that order;
  3. floor: by floor `level` (no level = 99), then floor name; rooms without a floor after all floors;
  4. room name (case-insensitive, natural language order);
  5. "General" always last.
- **A room is shown** when the user may see at least one thing in it: a tile, a scene/script, a camera, or a room
  sensor (temperature, humidity, openings, motion, safety). Otherwise it is left out everywhere (§12 D6).
- Room icon and picture come from the HA area.

## 6. Names
1. Name = owner rename on this screen (§9) › `friendly_name` › registry name › the id after the dot with `_`/`-` as
   spaces, first letter upper case.
2. Inside a room, drop the room name at the start **only at a word boundary**: the name starts with the room name
   (case-insensitive) **and** the next character is a space, `-`, `_`, `:`, `·`, `|` or the end. Remove those
   separators. If nothing is left, keep the full name. First letter upper case.
   "Kitchen AC" in Kitchen → "AC"; "Kitchenette light" in Kitchen → unchanged; "Majlis" in Majlis → "Majlis" (§12 D4).
3. Device names are never translated. Our own words follow the C9 table (rooms "الغرف", scenes "المشاهد", climate
   "التكييف", security "الأمان", General "عام") and `ajnetweb-ui/docs/07-ui-rules.md` §3.

## 7. Order inside a room
- Groups in this order: access, lights, climates, fans, covers, switches, vacuums, alarms, valves, scenes, scripts
  (= `GROUPS` in model.js; media and cameras have their own places).
- Inside a group: by name (case-insensitive). The screen owner's order (§9) wins.

## 8. Pages – what goes where
| Page | Shows | Rule |
|---|---|---|
| Home | the owner's chosen tiles/bands; nothing chosen → automatic: the user's home room first, then climate, lights, a scene, covers, a lock from the rest | may only show what §2–§4 allow |
| Rooms / room page | §5 rooms with §7 tiles, room sensors in the header, the room's cameras (§4.4) | |
| Scenes | §4.4 `scenes` | automations are never shown |
| Climate, Lights | every allowed entity of that group, grouped by room | |
| Security | openings, motion, safety of the allowed rooms + §4.5 | |
| Cameras | §4.4 `cameras`; tap = AJ full-screen viewer (never HA's own dialog on kiosk screens) | camera entities from CCTV (C12) |
| Door station | only with `door_station`; doors from `sensor.ajnetweb_doorbell`, Open only for `open_doors`; stations with `snapshot: "last_event"` show the last visitor's picture (labelled so, no polling), live view = `door/webrtc` | C13 |
| Music | Music Assistant players the user may use; playlists per C15, YouTube links per C16 | |
| Bell | §4.4 `notifications`; HA persistent notifications (`ajnetweb_<slug>_…`), doorbell rings, alarms | C14 |

## 9. Changes the screen owner may make (allowed to differ)
- **Panel** (HA user data `aj_panel_*`, C6): hide, rename, show a switch as a light (`kinds`), order, room order, Home
  tiles (`favs`), move to another room, cover style.
- **Dashboard** (Studio `project.json`): exclude entities, hide areas, room order, Home bands and layout, favourites.
- These may rename, reorder, hide or move **for that screen only**. They **never show** something §2–§4 hide.
- Wanted later (O4): one shared place so a hide on the dashboard also hides on the panel.

## 10. How to change a rule (both chats, in this order)
1. Write the change here first, in **both** copies, raise the version at the top and add a change-log row (§13).
2. Change the master (model.js / dashboard.js) and its tests; then the panel (Dash.java + HaTest) – or add a numbered
   item to §12 for the other chat in the same commit.
3. Update the conformance fixture's expected result (§11).
4. If a data format changed: INTEGRATION.md contract + change log + open item.
5. Customer-visible → customer video row (`aj-audio/docs/customer-videos.md`).

## 11. Proof that the screens agree – conformance fixture
- `docs/standards/conformance/house.json`: one test home (areas, floors, devices, entity registry with labels, states,
  `sensor.ajnetweb_room_access` with an admin, a whole-home user, a room-restricted user, a label-restricted user, a
  features-only user, `sensor.ajnetweb_doorbell`).
- `docs/standards/conformance/expected.json`: for each user → `rooms[{id, name, tiles[{entity_id, kind, name}]}]`,
  `scenes`, `cameras`, `doors`, `alarms`, in display order.
- Each implementation has a test that builds its model from `house.json` and compares with `expected.json`:
  dashboard → `ajnetweb-ui/test/`, panel → `apps/panel/test/HaTest.java`, phone → `test/` (Dart). Same two files in
  both repos (identical copies, like this one). Dashboard test: `ajnetweb-ui/test/conformance.test.mjs`
  (`AJN_PRINT=1 node test/conformance.test.mjs` prints what the dashboard shows now). Tile names in rooms and the order of
  `scenes` / `cameras` use the names of §6 (without the room name), also for things outside the allowed rooms.
  A rule changes → first this text, then `expected.json` by hand, then the code.
- Keys the panel test reads (v2). `house.json`: `floors`, `areas`, `devices`, `entities`, `states` = lists exactly as Home
  Assistant's websocket returns them; `users[{id, name, is_admin}]`; `options` = the Studio options (optional).
  `expected.json`: `users.<id>` → the lists above; `kind` = the "Panel tile" column of §3; `scenes`, `cameras`, `alarms` =
  entity ids. The room "General" has id `""`.

## 12. Known differences today (fix list)
| # | Difference | Rule | Fix in |
|---|---|---|---|
| D1 | ~~Labels `aj_hide`, `aj_<user>`, `aj_all`, `aj_show` work only on the panel~~ | §2.6, §4.2, §4.4 | ✅ Dashboard 3.25.0 |
| D2 | ~~Panel shows `input_boolean` as a switch; dashboard doesn't~~ | §3 last row | ✅ AJ Panel 0.24.0 (to check on the panels) |
| D3 | ~~Dashboard does not skip the §2.3 platforms (e.g. `mobile_app` phone sensors, `sun`)~~ | §2.3 | ✅ Dashboard 3.25.0 (media players stay on the Music page) |
| D4 | Both drop the room name without a word boundary ("Kitchenette" → "Ette"); panel strips `\|`, dashboard doesn't | §6.2 | ✅ panel 0.24.0, dashboard 3.25.0 |
| D5 | ~~Panel sorts floors with the same level by room name only, not floor name~~ | §5 order 3 | ✅ AJ Panel 0.24.0 (to check on the panels) |
| D6 | Empty rooms: dashboard drops camera-only rooms, panel drops sensor-only rooms | §5 "A room is shown" | ✅ panel 0.24.0, dashboard 3.25.0 |
| D7 | ~~Dashboard lists the user's `home` room first; panel only opens on it~~ | §5 order 1 | ✅ AJ Panel 0.24.0 (to check on the panels) |
| D8 | ~~Panel ignores `features.scenes` (O19)~~ | §4.4 | ✅ AJ Panel 0.24.0 (to check on the panels) |
| D9 | ~~Panel ignores Studio `exclude_entities` / `hidden_areas` / `room_access` (O4)~~ | §2.7, §4.1 | ✅ AJ Panel 0.24.0 (to check on the panels) |
| D10 | ~~Panel polls the door picture of smart stations (`snapshot: "last_event"`) as if live (O20)~~ | §8 Door station | ✅ AJ Panel 0.24.0 (to check on the panels) |
| T1 | ~~Conformance fixture + dashboard test missing~~ | §11 | ✅ Dashboard 3.25.0: `conformance/house.json`, `expected.json` (6 users); dashboard passes all |
| D11 | Panel sorted the kinds in a room in its own order and did not treat `tamper` as a safety alarm | §7, §3, §4.5 | ✅ AJ Panel 0.24.0 |
| T2 | ~~Panel conformance test missing~~ | §11 | ✅ runner in HaTest, starts by itself when the two files (T1, format in §11) are there |
| D12 | ~~Panel limits an **admin** too when the label `aj_<admin name>` exists (the admin then sees only the labelled things)~~ | §1.2, §4.2 | ✅ AJ Panel 0.25.1 (test home passes) |
| D13 | ~~Panel hides safety alarms without the user's label from a label-restricted user~~ | §4.5 | ✅ AJ Panel 0.25.1 (test home passes) |
| D14 | ~~Panel keeps the room name in scene names of rooms outside the allowed ones, so the Scenes list is sorted differently~~ | §6, §7 | ✅ AJ Panel 0.25.1 (test home passes) |
| D15 | ~~Dashboard showed safety alarms only of the allowed, visible rooms~~ | §4.5 | ✅ Dashboard 3.25.0 |

## 13. Change log
| Version | Date | Change |
|---|---|---|
| 1 | 2026-12-31 | First version: written from model.js / dashboard.js (master) and Dash.java as they are on 2026-12-31; differences D1–D10, T1–T2 |
| 2 | 2026-12-31 | Panel side of D2, D4–D10 and T2 done in AJ Panel 0.24.0; D11 found and fixed; §11 names the keys of the conformance files |
| 3 | 2026-12-31 | Dashboard side of D1, D3, D4, D6, D15 and T1 done in Dashboard Suite 3.25.0; the test home found D12–D14 on the panel |
| 4 | 2026-12-31 | D12–D14 done in AJ Panel 0.25.1: panel and dashboard both pass the test home for all 6 users |
