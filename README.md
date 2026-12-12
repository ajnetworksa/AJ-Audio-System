# AJ Audio System

Multi-room audio for Tuya/Zigbee wall panels (Judian, DSPPA/YJY, Auxdio…): every panel is a speaker,
panels group and play in sync, phones play from any app, panels show what's playing and who.

| Start here | |
|---|---|
| [docs/goal.md](docs/goal.md) | what we build, requirements R1–R10, non-goals |
| [agent.md](agent.md) | rules, devices, key technical facts — read before working |
| [docs/process.md](docs/process.md) | build / test / release / documentation workflow |
| [docs/progress.md](docs/progress.md) | status, next steps, decisions, dated log |
| [docs/bug.md](docs/bug.md) → [docs/bug_fix.md](docs/bug_fix.md) | bugs (BUG-###) and their fixes (FIX-###, same number) |
| [docs/troubleshoot.md](docs/troubleshoot.md) | how to collect and read logs |
| [docs/ui.md](docs/ui.md) | phone app + panel app screens |
| [CHANGELOG.md](CHANGELOG.md) | release history, how version numbers are chosen |

## Repository layout

| Folder | What |
|---|---|
| `apps/panel/` | **AJ Panel** – primary app on every panel: sync player + now playing + pause here / leave group |
| `apps/phone-flutter/` | **AJ Audio Client**, Flutter (Android + iOS): rooms, groups, "Play my phone" (Android) |
| `apps/setup-flutter/` | **AJ Audio Installer**, Flutter (Android + iOS): rooms, groups, users, logs, panel updates |
| `apps/zigbee-survey/` | **AJ Zigbee Survey** – phone + USB Zigbee coordinator: coverage survey on floor plans, coordinator info, ZHA/Z2M health, PDF report |
| `server/` | AJ Music Assistant: `ajsnap` provider fork + patches → Docker **and** local HA add-on |
| `tools/` | `build_java_apk.sh`, `deploy_ajpanel.bat/.ps1` |
| `.github/workflows/` | CI: Flutter APK + unsigned IPA, Java APKs |

## Git
GitHub `ajnetworksa/AJ-Audio-System` (private), pushed by the owner. Every push to main that changes an app builds a
GitHub Release (APKs + IPA). APKs/IPAs are never committed.

**iPhone:** the IPA from CI is **unsigned** – it cannot be installed as it is. Sign it at install time (Sideloadly /
AltStore with an Apple ID, or a paid developer account).

Licence: proprietary – see [LICENSE](LICENSE); third-party parts in [NOTICE.md](NOTICE.md).
