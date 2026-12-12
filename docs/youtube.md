# YouTube and YouTube Music in the rooms (no Cast)

How every room plays YouTube without Google Cast. INTEGRATION.md C16.

## 1. One-time setup on the server: YouTube Music in Music Assistant (installer)

You need a **YouTube Music Premium** account. Free accounts are not supported by Music Assistant.
The login is a secret. Type it only in Music Assistant. Never put it in a chat, a file, the repo or a log.

1. **PO token helper.** In Home Assistant, install and start the **"YT Music PO Token Generator"** add-on (Music Assistant's
   YouTube Music page links to it). Music Assistant uses it at `http://127.0.0.1:4416` (the default, nothing to change).
2. **Login cookie.**
   1. Open a private / incognito browser window and sign in at `music.youtube.com`.
   2. Press F12 → **Network** → reload the page → click a request to `music.youtube.com` (for example `browse`).
   3. Under **Request headers**, copy the whole value of **Cookie**.
   4. Close the private window **without signing out** (signing out kills the cookie).
3. **Add the provider.** Music Assistant → Settings → Providers → **Add** → **YouTube Music**:
   - Username: the Google account email. For a brand account, use its 21-digit id.
   - Login cookie: paste the cookie.
   - Turn on **Include videos in search**, so YouTube videos show in search too.
   - Save.
4. **Test.**
   - Panel → Music → search a song. Results from YouTube Music are marked "YouTube".
   - Phone → YouTube app → Share → AJ Audio Client → pick a room.

**When it stops working**, Music Assistant's log shows `401: Unauthorized` or `Unable to fetch PO Token`. The cookie has
expired: repeat step 2 and paste the new cookie into the provider.

**Limits:**
- There is no official Google API, so it can break when YouTube changes something.
- Sound quality is AAC 256 kbps.
- There is one YouTube Music account for the whole house. Everyone's *own* playlists still stay separate: they are
  Music Assistant playlists named `… (@user)` (C15).

## 2. Playing YouTube in the rooms

| From | How | What happens |
|---|---|---|
| Panel with the YouTube app (Android 10 panels) | Music → **▶ YouTube**, watch, then **Share → "Play in my rooms"** | The video's sound plays through Music Assistant where this room plays now, in sync in every room. |
| Any panel (including Android 8.1) | Music → paste a YouTube link in Search | Same as above. |
| Android phone | YouTube app → **Share → AJ Audio Client** → pick a room or group | Same as above; the phone is free and can leave home. |
| iPhone | YouTube → Share → **Copy link**, then AJ Audio Client → Music → **Paste** | Same as above. |
| Panel or phone, an app that has no Music Assistant provider | Panel: Share this panel's sound (Android 10 panels). Phone: **Play my phone** | The device's own sound is captured and sent (needs Android 10+). |

How it works: a YouTube video id is also a YouTube Music id, so the link becomes `ytmusic://track/<id>` and Music Assistant
streams it to the rooms like any song. No screen capture and no WebView, so it is light on the panels.

Why there is no YouTube *web page* inside AJ Panel:
- Google blocks Google sign-in inside apps' built-in web pages (`disallowed_useragent`), and we don't get around another
  company's sign-in (agent.md rule 1).
- The PX30 panels' WebView 61 is too old for today's YouTube.
- A web page's sound could not be shared to the other rooms anyway.

## 3. Music without Cast – all the ways (Android and iPhone)

| You use | Route | Automatic? |
|---|---|---|
| Panel Music page, AJ Audio Client Music tab, HA app (Media / AJ Netweb Music card, O17) | Music Assistant plays straight on the room or group | yes |
| Spotify app | Spotify Connect from Music Assistant: Spotify → devices → your room | Android: the offer notification says so |
| iPhone, any app | AirPlay: Control Centre → AirPlay → "<room or group> \| Music Assistant" | yes (iOS) |
| Android, any other app | AJ Audio Client **offers "Play in <my room>"** when the app starts playing → one tap = Play my phone | one tap (Android asks "Start recording?" unless `tools\phone_allow_capture.bat` was run once for that phone) |

The offers need **notification access** for AJ Audio Client (Settings in the app → "Offer to play in my room").
"Not now" silences that app for an hour. "Play my phone" reconnects by itself after a Wi-Fi drop and can stop by itself
after 2 minutes of silence.
