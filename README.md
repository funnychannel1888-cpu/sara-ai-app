# SARA AI Assistant - Version 9.5

## Build in Termux

First time only: `bash setup.sh`. Then:

```bash
cd ~/storage/downloads && rm -rf SaraAI && unzip SaraAI_v9_5.zip && cd SaraAI && bash build.sh
```

APK is copied to `~/storage/downloads/SaraAI.apk`.

## What is new in v9.7 - Cloud build + in-app OTA updates

- `Updater.kt`: update.json check (HTTPS, safe JSON, appId/versionCode check, mandatory flag, offline/malformed handling, interval throttle), resumable downloader with progress, size + SHA-256 + package + versionCode + **signing-certificate match** verification, PackageInstaller session install with pending-user-action receiver, FileProvider fallback, cleanup of stale files.
- **Settings > Update Center** (dark Jarvis style): installed/latest version, status, release notes, last check, auto-check switch + interval, Check / Download / Install / Retry.
- `.github/workflows/android-build.yml` (tag or manual): JDK 17 + SDK + Gradle 8.9, persistent signing from GitHub Secrets (never creates a new key), apksigner + aapt2 verification, SHA-256, update.json, GitHub Release. `compile-check.yml` compiles every push and prints Kotlin errors.
- `version.properties` + CI auto-increment of versionCode. Read **OTA_SETUP_URDU.md** (signing-key migration is critical) and **TEST_CHECKLIST.md**.
- **Not built or tested in the authoring environment** (no SDK/Kotlin/GitHub access).

## What is new in v9.5 - Mehar Jarvis AI dashboard (landscape 16:9)

- **Whole app is now landscape** (sensorLandscape) and everything lives inside a centred **16:9 frame** (YouTube-video ratio) on a purple-blue background, like the supplied dashboard picture. Files: `Jarvis.kt` (Frame169, OrbView, WaveView, BarView) and the `JARVIS DASHBOARD` block at the end of `MainActivity.kt`.
- **Top bar (all real values)**: System Online/Offline, Session LIVE VOICE/Standby, API keys (Gemini/OpenRouter set, bar), RAM of the app, Network with a real ping (gstatic generate_204, every 20 s), profile button.
- **Sidebar, 11 pages**: Dashboard, Voice Assistant (live voice start/stop + Hey Sara, language, voice), Live Workspace (SARA's live work + files), Tasks & Agents, Browser (Chrome, link, web search, deep research, my websites), Schedule (Google Calendar 14 days, new calendar event, alarm), Projects (new website / Android app, my websites), Files (documents + files SARA made), Memory, Integrations (Google, WhatsApp, Termux), Settings. Bottom: Connected dot + model chip.
- **Dashboard centre**: animated orb + waveform that react to SARA's real voice level, mic button (live voice on/off), input bar (type a message; `task: <work>` or `kaam: <work>` starts an Auto Task directly), last reply shown under the greeting for 90 s.
- **Right side**: Live Workspace card (last real steps/events, moving bar while a task runs) and Current Tasks list with progress, plus **Pause / Resume / Stop** buttons (Pause is new: `Tasks.pause()`, the task stops at the next step).
- **Settings redone** as a landscape grid (8 hubs + About, Brand name, Diagnostics, Reset). Every old setting is still reachable. Appearance has a switch to go back to the old portrait SARA home, and a field to rename the dashboard (default "Mehar Jarvis AI").
- Manifest: `SET_ALARM` permission (alarm button). Light theme is ignored by the Jarvis dashboard (dark only).
- **Not compiled in the authoring environment** (no Android SDK / Kotlin compiler): first build may show a few compile errors. Send the `error:` lines from `build.sh` and they will be fixed.

## What is new in v9.3

- **New dashboard** (home) built from the supplied artwork (res/drawable-nodpi/sara_dash.jpg): live status pill, speech bubble with SARA's last reply, version card, animated mic rings, tappable gear / camera / gallery / mic / chat. The character is animated on top of the picture: eye blinks, lip-sync from the voice level, and the hand under the chin sways softly (mesh warp with fixed borders, the head stays still). `DashView.kt`.
- **New Settings hub** (8 tiles + About + Reset, like the supplied design). Every old setting is still reachable: tiles open AI Brain & Research, Voice & Language, Phone Control, Connections, Memory & Storage, Privacy & Security, Appearance, Updates & Modules, About; "About > Version (5 taps) > Advanced" still lists everything. Appearance has a switch "Purana (Classic) dashboard" to get the old blonde character home back. Custom characters imported by the user still use the old home.
- New icons (chip, phone, link, db, rocket, refresh, crown), ACCESS_NETWORK_STATE permission (Online/Offline status).

## What is new in v9.2

- **Build fix**: v9.1 did not compile (`find_on_screen` tried to modify an immutable list in SaraAccessibilityService). Fixed; the whole diff against v8.1 (the last build that ran) was re-read line by line.
- **Settings > About > Diagnostics**: real tests (internet, Gemini key, OpenRouter, permissions, a speaker beep, recent activity log) with a Copy button, to find why voice / clicks misbehave.
- API keys are cached in memory after the first Keystore decrypt (Keystore on every call was slow).
- If the build still fails: `bash build.sh 2>&1 | tee ~/storage/downloads/build_log.txt | grep -E "^e: |error:|What went wrong" | head -30` and send those lines.

## What is new in v9.1

- **Slowness fixes**: Router no longer re-downloads the model lists on every request when the first attempt failed (10-minute back-off, stale refresh in the background); Mind writes to the database on a background thread; Gmail search fetches messages in parallel; accessibility change-events are enabled only while a click/scroll is being verified (always-on events slowed phones with feeds/video).
- **Fast screen reading**: descendants of the window are prefetched in one call on Android 13+, compact read_screen output (fewer tokens), new `find_on_screen(text)` and `type_in(field, text, submit)` tools (no full screen read needed).
- **Deep Research** (`deep_research`, `research_status`, `research_report`, `research_stop`) and instant `search_web`: parallel web searches in the backend with Gemini search grounding, a gap/contradiction pass, and a sourced report saved to files and Mind. Uses the free Gemini quota; a 429 is reported, never switched to paid.

## What is new in v9.0

See AUDIT_REPORT.md (what was found, fixed, and what is NOT done) and BUILD_URDU.md (build guide for phone + Termux).
- API keys (Gemini, OpenRouter) encrypted in the Android Keystore; old plain keys migrate automatically.
- Free-only model policy: OpenRouter paid models are never used unless the user turns on "Paid models ki ijazat". 429/402 give a clear message instead of silently switching.
- Mind redacts API keys, tokens, passwords and OTPs before saving.
- New tools: permission_status, share_text. New default theme "SARA Night" (#060913 / #0c1122, violet and cyan).
- Not compiled in the authoring environment (no Android SDK): first build may show compile errors.

## What is new in v8.1

- **Google connector** (Settings > Google Account): OAuth 2.0 with a Desktop-app client, loopback 127.0.0.1 and PKCE; tokens are stored AES-GCM encrypted in the Android Keystore; the password never reaches SARA. Tools: gmail_search, gmail_read, gmail_draft, gmail_send (only with explicit user confirmation), calendar_list, calendar_create, drive_search. Setup guide inside the app. Publish the OAuth app "In production" or the token expires after 7 days.
- **Fast phone control**: `scroll_read` (auto-scrolls and returns all unique text in one call, stops at the end of the list or when a wanted text appears) and `do_steps` (up to 10 verified steps in one tool call, stops at the first failure and returns the screen).

## What is new in v8.0

- **Mind (total memory)**: one database (mind.db) now receives everything: chats, every WhatsApp message received and reply sent, every tool action, website/app builds, tasks, documents, images, Termux, notifications, and automatic daily summaries. The `recall` tool searches it and an AI analyses the records in the backend before answering ("kisko kya jawab diya tha"). A summary of the last 24 h is injected at every session start.
- **WhatsApp auto-reply**: keeps replying continuously (limits relaxed: 60/h default, 40/h per contact, bot-loop guard), only real emergencies/credentials are held back, 3 send retries, contact history from Mind in every reply.
- **Model router**: the Gemini key's models and the OpenRouter key's models are listed and ranked automatically (saving a key analyses it). plan/code/review/fast roles, providers alternate when one is rate-limited, review always by a different model. Settings > About > Advanced > WEBSITE / APP BUILDER.
- **Website builder**: staged pipeline: analysis (features, data, design identity) -> contract -> frontend -> backend written from the real frontend calls -> frontend/backend match check -> second-model review -> smoke test of the API in Termux. OpenRouter key goes only into the server's .env. Edits keep existing functions (regression guard) and wire a new feature end to end.
- **Native app builder**: analysis + design identity, built-in design kit (colours, styles, card/input drawables), new crash checks (view type casts, permissions, ViewBinding, `!!`), second-model review before the first build, regression guard on edits.

## What is new in v7.9

- **Hey Sara (wake word)**: Settings > "Hey Sara" switch. A foreground microphone service listens with Android's speech recognizer; "hey sara ..." (or "sara ...") starts the Gemini Live session, anything said after the wake word becomes the first command. The session closes after 45 s of silence and listening resumes. Custom phrase / language: Advanced > HEY SARA. Needs Mic permission, Google speech service, and Battery "Unrestricted". After a reboot open the app once.
- **Settings shortened**: one page with only the essentials (API key, Hey Sara, language, voice, character, phone control, WhatsApp assistant, Privacy Lock, permissions, About). Bigger readable fonts. Everything else keeps its default and the old pages live under About > Version (5 taps) > Advanced > "PURANI SAB SETTINGS".
- **WhatsApp assistant**: batches several quick messages into ONE reply (3.5 s), drops the reply if a newer message arrives meanwhile, never sends money/OTP/password messages to the AI (notification instead), urgent/emergency alert notification, skips photo/voice/sticker, human-like typing delay, 6 replies/hour per contact, optional quiet hours, "only these people" list, notes about people, history kept across restarts.
- **Faster screen control**: click verification now uses accessibility events (about 0.2 s instead of 2-3 s with two screenshots), shorter waits everywhere, off-screen subtrees skipped while reading, typing focuses without a fixed 300 ms wait and long text is pasted in one go.
- **Fixes**: send/post/delete/toggle buttons are never auto-clicked a second time when verification was unsure (could double-send or undo a toggle); torch crash on phones without flash; quick tools (task_status, stop_task, ...) no longer wait behind a long tool; WhatsApp replies within 12 s of a previous reply were silently dropped.

## What is new in v7.5

- **Native app builder**: `build_native_app(goal, name?)` writes a whole Kotlin/XML Android project (plan -> web research -> contract -> every file in full), checks resources for free (R.id / R.layout / R.string / @drawable ...), copies it to Termux (`~/sara_native/<id>`), runs `gradle assembleDebug` in the background and polls the log. Compile errors are parsed (file + line), the broken files are rewritten and the build repeats (up to 8 rounds; same error 3 times = stop). Result: `Downloads/<id>.apk` + notification. Missing libraries are dropped automatically.
- **fix_native_app(name, request?)**: new features, bugs and crashes in the SAME app. Every generated app installs a crash handler (SaraCrash) that writes `Downloads/<id>-crash.txt`; SARA reads it, fixes the root cause and rebuilds a new APK. Last 3 backups kept.
- Needs Termux ready and `bash setup.sh` done once. First build downloads libraries (5-15 min); later builds are faster.
- Wake lock for background builds raised to 150 minutes.

## What is new in v7.4

- **Project Builder (Google AI Studio style)**: `build_project(goal, name?, backend?)` builds a BIG multi-page website / web app / admin panel in the background (10-30 min, own foreground notification). Steps: plan (6-14 files) -> web-search research for things it does not know (Gemini Google Search grounding) -> shared contract (css variables, js API, element ids, storage keys) -> every file written in full with a 40k-token budget (cut-off files are continued automatically) -> self check -> auto fix -> publish.
- **Self checks**: missing linked files, missing element ids, onclick handlers that are not defined, dead buttons, unfinished HTML/CSS/JS; with Termux installed the project is copied to `~/sara_projects/<name>` and every JS file is syntax-checked with `node --check`. Up to 2 automatic fix rounds; leftovers are reported honestly.
- **Admin pages**: login gate, dashboard stats, add/edit/delete tables, search, settings, export/import, all wired to a localStorage data layer (works offline). `backend=true` also writes `server.js` (Node built-ins only, JSON file storage, REST /api) and starts it in Termux on port 8800 (needs `pkg install nodejs`).
- **improve_project(name, request?)**: the SAME project is changed (new feature/page/colour) or repaired; only the needed files are rewritten, a backup is kept in app storage (last 3). Empty request = re-check and auto-fix.
- `project_status`, `stop_project`. Then `create_app` / `build_apk` turn the project into an installable app (APK includes all files).
- Long typing: prompts for AI apps (ChatGPT/Claude/Gemini) are now written long and detailed.
- Llm: new `longWait` (7 min read timeout) and `search` options.

## What is new in v7.3

- **Screen reading / clicking rebuilt**: real screen size is used (taps near the bottom were landing too high because the navigation bar was left out); stale element numbers are rejected (app changed, list older than 45 s); only a real small parent is clicked, else a true finger tap that waits for the gesture to finish; every click is VERIFIED (accessibility tree + tiny screenshot diff) and the tool result now says "NAHI hua" / "WARNING: screen did not change" instead of claiming success. New tool `click_visual(description)`: screenshot + Gemini box detection to tap buttons that accessibility cannot see (InShot, CapCut, games). The task agent gets a screenshot whenever the screen list has fewer than 8 items.
- **Websites are edited, not duplicated**: list_websites, read_website, update_website (same site, backup index.prev.html), patch_website (find/replace), site_add_image (AI image or gallery photo into images/). create_website refuses an existing name.
- **Apps**: create_app = installable PWA (manifest, service worker, icons; Chrome > Install app). build_apk = real WebView APK built in the Termux terminal from the site (needs the SaraAI build setup; output Downloads/<name>.apk).
- **Privacy**: Privacy Lock (blocks phone/screen/messages/Termux tools, auto-reply, helper, screenshots); Activity Log (what/when, never content); protected apps (bank / payment / password apps are never read or screenshotted, list editable); notifications are no longer collected in the background and the old queue is cleared at session start, read_notifications reads the current notifications only when asked; mic sessions are logged. Termux file copy now uses chunks (single commands over 128 KB failed).

## What is new in v7.2

- **create_website tool**: "website banao" now writes ONE self-contained HTML file, saves it inside SARA (sites/<name>/index.html), copies it to Files app (Documents/SARA/<name>.html) and to Termux (~/sara_sites/<name>/index.html), starts a tiny local server (127.0.0.1:8765) and opens http://localhost:8765/<name>/ in Chrome. Settings > Phone & Messaging > Meri Websites lists / reopens / deletes them.
- **Termux visibility**: approved commands now run in a visible Termux session (switch "Commands Termux mein dikhao"); Termux screen shows full command and output on tap, and "Termux ki files dekho" lists ~/sara_sites and home.
- SARA must now report what it did and where, and verify files with ls before claiming success.

## What is new in v7.1

- Fixed layout bug: rows with a status badge or switch (Termux, Phone Unlock, Documents, Tasks, Permissions) showed huge empty cards with no text. Termux connection confirmed working (python --version returned).

## What is new in v7

- **New Settings** (6 cards like the design): AI & Accounts, Character & Conversation, Appearance & Animation, Phone & Messaging, Privacy & Security, About. Only essential options are shown; everything else keeps its default and lives in the hidden Advanced page (About > tap Version 5 times). Check for Updates (set a link to a version.json: {"version":"7.1","url":"https://..."}).
- **503 / rush fix**: Gemini text calls retry with waiting on 503/429/network errors, then fall back to flash-lite / pro models automatically; short readable errors.
- **WhatsApp assistant**: Reply Delay (instant / 15 / 30 sec) and Reply Limit (15 / 20 / 50 / unlimited per hour).
- **Language Lock** (always reply in the chosen language), **Edge Glow** (screen edges glow while SARA listens/speaks; over other apps if "display over other apps" is allowed).
- **Phone Unlock by voice**: PIN/password stored encrypted with Android Keystore, never shown to the AI. Off by default. Pattern lock is not supported.
- **Termux connection**: voice-run commands via RUN_COMMAND. Read-only commands run at once; all others need Allow in a notification. One-time setup inside Settings > Phone & Messaging > Termux.
- **Documents**: add PDF / text / csv / image, ask questions (screen or voice).

## What is new in v6

- **Auto Tasks** (Features > Auto Tasks, or say it by voice): give one big goal; a background agent reads the screen and operates the phone step by step (own foreground service, keeps screen awake). Pauses and notifies you for login / captcha / OTP; asks once before the final Post / Upload / Create (switch off in Advanced). Live log, Stop, Resume, history.
- **Playbooks** inside the agent: YouTube channel + logo + banner, TikTok / YouTube upload with hashtags, video editing in CapCut (captions, filter, export), installing missing apps from Play Store.
- **Image maker**: `make_image` creates logo / banner (Gemini image model, else SARA draws one) and saves to Pictures/SARA. `list_media` lists gallery videos so the right file can be picked. `install_app`, `app_installed`.
- **Memory recall**: every chat message is time-stamped; actions and tasks go to a journal; `recall` searches all of it ("kal maine kya kaha tha"). UI: Memory > Yaaddasht mein dhoondo, and the Recall tile.
- Fixes: `copy_text` tool was declared but not implemented; mic button state during reconnect; model no longer refuses with "I cannot control this app" (prompt rewritten).

## What is new in v5

- Stability: crash log (shown on next start, also Settings > Advanced > Diagnostics), no full-screen redraw on every state change (the "flash"), cached bitmaps (no memory churn), hardened audio, guarded network callbacks.
- Gemini Live: auto-picks a working Live model for the key, handshake test in the API key dialog, readable error messages, auto-reconnect with session resumption and context compression (falls back automatically if the server rejects them), half-duplex mic so SARA does not interrupt herself.
- Phone control: numbered screen reading (read_screen -> click_index), safer typing (focus, replace, paste fallback, submit), swipe, long press, wait, password fields are never read or typed.
- AI apps: ask_ai_app opens ChatGPT / Claude / Gemini / Copilot, types the prompt, sends it and reads the answer.
- WhatsApp: send by name or number (draft first when confirmation is ON), direct reply to notifications, read a chat, WhatsApp Assistant (Off / Ask / Auto) with limits, block list and log.
- Mood engine: moods, nok-jhonk level, "chup kyun ho?" nudges, mild playful quarrels. Always honest that SARA is an AI; jokes stop when the user is really upset.
- Characters: import any image, adjust zoom/position, optional lip-sync mouth, remove plain background. The character never moves except blink (default) and lips.
- Animations: Particles, Nebula, Orbit, Aurora, Starfield, Fireflies, Waves, Rain.
- Settings: only essential items on the main page; everything else is under Advanced with sensible defaults.

## Limits

- Task agent is best-effort: app screens change, and it cannot pass login, captcha, OTP, payment or phone verification (it asks you). Apps that block accessibility (banking) cannot be controlled. Video editing means using the editor app's own tools (auto captions, filters, export), not frame-perfect editing.
- Needs the Gallery permission (Settings > Permissions) for list_media. Image model name can be changed in Advanced.

- Android may block Accessibility in secure screens and banking apps.
- OpenRouter is for typed chat only; voice and phone tools use Gemini Live.
- API keys are stored in the app's private preferences.
- This build could not be compiled in the authoring sandbox (no Android SDK); it was reviewed by hand.

## What is new in v7.6
- Native apps: crash-on-open fixes (manifest sanitising, AppCompat theme, launch static checks, crash reports saved to Downloads for auto-fix).
- Termux: no more repeated Allow. Mode Auto (only dangerous commands ask), Hamesha poochho, Sab. Duplicate pending commands are not re-asked. Normal commands return real output.
- Owner & Mehmaan mode (opt-in, default OFF): secret word, guest question log (+ optional photo), 30-day auto delete.
- Girlfriend persona with honest disagreement; says plainly when she cannot do or understand something.
- Not implemented: voice-ID, face match, wake-while-off.

## What is new in v7.7
- Kaam ki screen (main settings): live log of what SARA is doing (code being written, searches, actions, results) and a Files list (zip/APK/images) with Open/Install and Share.
- Screen reading: new `see_screen` tool = careful vision description (no guessing) + numbered accessibility list. `analyze_screen` now uses it.
- click_visual: two-pass locate (full screen, then zoomed crop) for more accurate taps.
- Prompt: must call see_screen before describing the screen; says "saaf nazar nahi aa raha" when unsure.

## What is new in v7.8
- Native app crash fix: SwitchCompat `showText` without text caused NPE in StaticLayout at startup; now stripped from layouts/Kotlin before every build and forbidden in the coder prompt.
- Character poses (`set_pose`): wave (animated hand), sit, stand, portrait, nod, shake, jump, bow. Whole-image animation, not real limbs.
- Home screen button (top right) opens "Kaam ki screen" (live work log + files).
