# AJ Standard Work Instructions – version 1, 2026-12-31

**The steps every person and every AI chat follows for every change** in `aj-audio`, `aj-netweb-addon` and
`aj-netweb-platform`. Kept **identical** in each repo at `docs/standards/WORKFLOW.md` (the "check" compares them).
Repo details (build commands, folders, golden rules) stay in each repo's own file – `aj-audio/agent.md` + `docs/process.md`,
`aj-netweb-addon/AGENTS.md`, `aj-netweb-platform/AGENTS.md`. This file gives the **order** and the **done** criteria.
If a repo file and this file disagree, the stricter rule applies; tell the owner so one of them gets fixed.

## Who works where
| Chat | Repos it changes | Never changes |
|---|---|---|
| **AJ Netweb chat** | `aj-netweb-addon`, `aj-netweb-platform` | `aj-audio` |
| **AJ Audio chat** | `aj-audio` (panel, phone app, installer, AJ Music Assistant) | `aj-netweb-*` |
| **Check chat** | none (report only, unless the owner asks for a fix) | – |

- Work only in the local copies in `D:\Devlopment\AJ\<repo>`. **Never push, never open or merge pull requests** – the owner
  pushes. Never `git pull`, `reset`, `rebase` or `checkout` over someone's uncommitted work.
- Something the other chat's repo must do → a hand-over (Step 7), never an edit in its repo.

---

## Step 1 – Start of every session
1. Read: this file → your repo's rule file → `../INTEGRATION.md` (at least the contracts you will touch) →
   `docs/standards/DASHBOARD-RULES.md` if anything on a screen changes → the newest entry of `docs/progress.md`
   (aj-audio) or `docs/project-record.md` (aj-netweb-addon).
2. Open items for your side: INTEGRATION "Open integration items", DASHBOARD-RULES §12, and the latest check report
   (project doc `claude/integration-check.md` → "Last check").
3. `git status` and `git log -5`. Uncommitted changes you did not make → **stop and ask the owner** (another chat may be
   working there).
4. Tell the owner in one line what you are going to do.

## Step 2 – Understand before you change
1. Find what the change touches: contract (INTEGRATION C1…), screen rule (DASHBOARD-RULES §…), port, shared name
   (registry), licence, customer data. Your repo file has an "If you change …" table.
2. Read **both sides** of every contract you touch – the code that writes it and the code that reads it.
3. Ask the owner first (don't guess) when it touches: security or licensing, deleting anything, ports, a customer's
   installation, or when two rules disagree.

## Step 3 – Make the change
Rules for every repo:
1. **Additive only** across projects: add fields/options/keys, never rename or remove one another part reads; readers
   ignore unknown fields and treat a missing one as "not supported yet". Old panels, apps and agents keep working.
2. **One owner per name** (INTEGRATION registry). Need a new entity, label, port, endpoint or storage key → add it to the
   registry first.
3. **Screens follow DASHBOARD-RULES.md.** A screen-logic change starts there (its §10), in both copies.
4. **English + Arabic, right-to-left**, plain words (`ajnetweb-ui/docs/07-ui-rules.md` §3; same Arabic word for the same
   thing, C9).
5. **No secrets** in code, logs, telemetry, docs or commits; no customer data, real customer IPs or names in examples.
6. New options are optional with a safe default; generated files only by their build (never edit a bundle by hand).

## Step 4 – Test
| Repo | Always | Also |
|---|---|---|
| aj-netweb-addon | `ruff check .` · `pytest -q tests` · `cd ajnetweb-ui && npm ci && npm run build && node --test test/` and the committed bundles must equal the build (`git diff --exit-code -- dist ../ajnetweb_dashboard/www/ajnetweb-card-suite.js ../ajnetweb_*/www/ajnetweb-look.js`) · `node --check` / `bash -n` on add-on `www/*.js` and `run.sh` | screenshots of changed pages at 390 px and 1280 px, EN + AR, dark + light (07-ui-rules §6) |
| aj-netweb-platform | `control` unit tests | lab steps in `docs/TEST-REPORT.md` for anything an agent or the edge uses |
| aj-audio | `bash tools/build_java_apk.sh apps/panel` · panel JVM test (`HaTest`, as in `.github/workflows/android-java.yml`) · Flutter builds in CI | **every UI change on a real panel**: one big landscape panel and the 4" square one, EN + AR, pearl look (agent.md rule 10) |
| every repo | `python3 tools/secret-scan.py --staged` before each commit | conformance test once it exists (DASHBOARD-RULES §11) |

Not tested on real hardware → write **"to check on the panels / on the lab Pi"** in `progress.md` / `bug.md` /
`project-record.md` and in the commit body. Compiled only is not done.

## Step 5 – Document, in the same commit
1. `CHANGELOG.md` of each changed add-on or app.
2. aj-netweb-addon: the add-on's `README.md` **and** `DOCS.md` for every new feature, option, port, setup step or log
   warning (AGENTS rule 12). aj-audio: `docs/progress.md`, `docs/bug.md` / `docs/bug_fix.md`, `docs/ui.md` for UI.
3. Customer-visible change → its row in `aj-audio/docs/customer-videos.md`, changed videos marked `RE-RECORD`
   (INTEGRATION rule 7; AJ Netweb rows are section D).
4. Shared thing changed → `INTEGRATION.md`: contract text + change-log row + open items.
5. Screen logic changed → `DASHBOARD-RULES.md` in **both** repos (version + change log).

## Step 6 – Version
| What changed | How |
|---|---|
| an add-on | `python3 tools/release.py bump <add-on> <version> "<title>"` (CI fails without a bump) |
| AJ Panel | `versionName` + `versionCode` in `apps/panel/AndroidManifest.xml` |
| phone app / installer | `version:` in its `pubspec.yaml` |
| platform | note the change in `docs/` (FEATURES / TEST-REPORT) |

Patch = fix, minor = new feature, major = customers must reinstall or reconfigure (`[major]` / `[breaking]` in aj-audio
commit subjects).

## Step 7 – Hand-over to the other chat
1. Add or update the open item in `../INTEGRATION.md` yourself (number, owner repo, what exactly, which contract). It
   lives in the workspace root, outside the repos, so either chat may edit it – only the contract, change-log and
   open-item lines of what you changed.
2. Screen logic → add the line to DASHBOARD-RULES §12 in your repo's copy; the other chat copies it into its copy.
3. End your final message with this block (the owner pastes it into the other chat):
   ```
   For the <AJ Netweb | AJ Audio> chat (from <repo> <version>, <date>):
   - What I changed that you depend on: …
   - What you need to do: … (contract C…, file …)
   - Ship order: <which repo first> – readers must work with and without the new field
   ```
4. **Ship order:** the side that **writes** a value ships first (add-on publishes the field → panel reads it; platform
   endpoint → agent calls it). The reader must keep working while the field is missing.

## Step 8 – Commit locally
1. One logical change per commit, made right after the work. Never end a session with uncommitted work.
2. Subject: aj-audio `area: what was done` (areas `panel`, `phone`, `installer`, `server`, `ci`, `tools`, `docs`);
   aj-netweb-addon / platform `<Add-on> <version>: what was done` or `area: what`. Written for the owner – it becomes the
   release note.
3. Body: why · what was tested and where · what is still to check · ids (BUG-, FIX-, D-, O…, C…).
4. Names in commits: **no AI or model names** in aj-netweb-addon and aj-netweb-platform (their AGENTS rule 10/4);
   aj-audio follows its own history.
5. Never commit: secrets, `.env`, keys, certificates, licences, APK/IPA, `node_modules`, `__pycache__`, logs, client files.
6. Don't push. Tell the owner which repos have commits and in which order to push them (Step 7.4).

## Step 9 – Final message to the owner
```
Done: <one to three lines>
Versions: <add-on/app → version>
Tested: <what, where> · Still to test: <hardware steps>
Push: <repo 1>, then <repo 2>
<hand-over block, if any>
```

## Step 10 – The "check"
When the owner says **"check"**, the check chat follows project doc `claude/integration-check.md`: state of all three repos
(incl. unmerged branches), syntax + all tests, every contract both sides, DASHBOARD-RULES differences (§12) and the
conformance test, identical copies (`docs/standards/*`, `tools/secret-scan.py`, shared add-on files), then one report with
a section per chat, ranked High / Medium / Low with file and line.

## Definition of done – all must be true
- [ ] it works; the Step 4 tests pass (name them)
- [ ] checked on real hardware, or clearly marked "to check"
- [ ] English + Arabic, right-to-left
- [ ] changelog, README/DOCS or progress, version bumped
- [ ] INTEGRATION.md / DASHBOARD-RULES.md updated when shared things changed
- [ ] customer video row when the customer sees it
- [ ] secret scan clean
- [ ] committed locally, nothing left uncommitted
- [ ] hand-over written when the other chat has work

## Change log
| Version | Date | Change |
|---|---|---|
| 1 | 2026-12-31 | First version: steps from aj-audio agent.md/process.md, aj-netweb-addon AGENTS.md, aj-netweb-platform AGENTS.md and the owner's rules (local commits only, owner pushes, two chats) |
