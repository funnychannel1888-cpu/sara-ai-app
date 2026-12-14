# AI_GUIDE.md - read this first (for any AI/developer continuing SARA AI)

SARA AI ("Mehar Jarvis AI") is a Jarvis-style Android voice assistant. Package/applicationId: `com.sara.assistant` (never change it). Language: Kotlin. minSdk 26, compileSdk/targetSdk 34, AGP 8.x, Gradle 8.9, JDK 17.
Owner speaks Urdu / Roman Urdu and builds from a phone (Termux). Reply to the owner in simple Urdu. Give shell commands one at a time in separate code blocks.

## Repo and delivery
- GitHub: `funnychannel1888-cpu/sara-ai-app` (public). Releases + `update.json` are published there.
- Flow: change code -> push -> GitHub Actions compiles -> `bash ~/SaraAI/release.sh <version>` builds a SIGNED APK, publishes a GitHub Release -> the installed app's Settings > Update Center downloads it and updates in place.
- Workflows: `.github/workflows/compile-check.yml` (every push, debug compile, prints `e:` errors in the job summary), `.github/workflows/android-build.yml` (manual/tag release: build, sign, verify with apksigner + aapt2, SHA-256, update.json, publish).
- Versioning: `version.properties` holds the local base; CI picks versionCode = max(last published + 1, file + 1). Every release needs a NEW version name (re-running the same one fails with "already exists", which usually means the first run actually succeeded).
- SIGNING KEY IS SACRED: the existing installs are signed with the original Termux debug keystore, stored only in GitHub Secrets (`SARA_KEYSTORE_B64`, `SARA_KEYSTORE_PASSWORD`, `SARA_KEY_ALIAS`, `SARA_KEY_PASSWORD`) and checked against the repo variable `EXPECTED_CERT_SHA256`. NEVER generate a new key, change signing config, or ask the owner to uninstall (all chats/settings would be lost).

## Architecture (one Activity, UI built in code - there are NO layout XML files)
All Kotlin in `app/src/main/java/com/sara/assistant/`:
- `MainActivity.kt` (3000+ lines): all screens. State: `cur` (current page id), `stack`, `tab(id)`, `go(id)`, `back()`, `render()`. Routes live in `screenRaw()` (`when (cur)`), page titles in `titleOf()`. Helpers: `lin()`, `LinearLayout.put(view, w, h, weight, l,t,r,b)` (margins in dp, sizes in px), `tv()`, `iv(iconName,color)`, `dp()`, `ask()`, `confirm()`, `toast()`, `chooseSetting()`.
- Landscape "Jarvis" dashboard block (search `JARVIS DASHBOARD`): `jBuild()` (frame), `jTop()` (status bar), `jSide()` (sidebar; pages in `jNav`), `jCenter()` (orb, wave, input), `jRight()` (live workspace + tasks), `jPage()` (header for non-home pages), `jRefresh()` (live data every 1.5 s), `settingsScreen()` (tile grid), `jRowsGrid()` (turns any `Row` list into a no-scroll tile grid when `gridMode`; pages listed in `jGridPages`), `voicePage()`, `feelingsPage()`, `updatePage()`, `startOverlay()`, `jImmersive()`. Sizes use `jp()` (scaled dp) and `jt()` (scaled text). Colors/styles: `jPanel()`, `jPillBg()`, `NeonBg`.
- `Jarvis.kt`: custom views `OrbView`, `WaveView`, `WaveBgView`, `BarView`, `HeartView`, drawable `NeonBg`, `Frame169` (unused now).
- `Brain.kt`: live voice + chat brain, system prompt assembly, tool calls. `GeminiLive.kt`, `Llm.kt`, `Router.kt`, `LiveModels.kt`: models/networking.
- `Mood.kt`: personality + emotion engine (mood, nok-jhonk level, sulking/making up with `m_heat`/`m_warm`). Its guardrails MUST stay: no threats, blackmail, guilt-tripping, jealousy/control, isolation, abuse; drop the drama if the user is really upset.
- `Tasks.kt` (+`TaskService.kt`, `Work.kt`): auto tasks on the phone (accessibility). `Updater.kt` (+`UpdateInstallReceiver`): OTA. `OverlayService.kt`: floating icon. `Store.kt`: key-value settings (`Store.s/b/put`). Others: `Memory.kt`, `Mind.kt`, `Google.kt`, `WaAuto.kt`, `Sites.kt`, `Docs.kt`, `ApkBuilder.kt`, `Termux.kt`, `WakeWord.kt`, `Audio.kt`, etc.
- Settings rows use the private `Row(icon, title, sub, sw, onSw, badge, danger, del, act)` class with `rowsView()` / `sectionsView()`.
- To add a page: add id to `screenRaw()`, a title in `titleOf()`, an entry/tile (`jNav` or `settingsScreen()` tiles, or a `Row` in an existing hub), and map it in `jNavOf()` if it should highlight a sidebar item.

## Rules of work (how the owner wants it done)
1. Inspect the real code first (search before editing). Never rewrite from scratch; keep every existing feature, screen, animation and setting.
2. Research and think before coding (Android API levels, permissions, foreground-service types, Kotlin pitfalls). Prefer small, safe changes.
3. Never claim success without evidence. Say clearly what was compiled/tested and what was not. The compiler runs only in GitHub Actions; read the `compile-check` result after pushing.
4. Static sanity before delivery: balanced braces/parens, unique function names, all referenced helpers exist, `0xFF......` color literals need `.toInt()`.
5. Keep the owner's secrets out of chat: never ask for tokens/keys on screen; never print secrets.
6. Preserve data: no destructive migrations; keep Store keys backward compatible.
7. Deliver either a full zip of the project (same folder name `SaraAI`, keep `.git`) or exact complete files, plus the exact Termux commands to apply and release them.

## Known gotchas already fixed (do not reintroduce)
- `android.useAndroidX=true` is required (androidx.core FileProvider). Maven Central mirror is in `settings.gradle.kts` (GitHub runners get HTTP 429).
- CI replaces nothing in `Updater.kt` now; the update URL is the constant `UpdateConfig.DEFAULT_URL`.
- apksigner prints `V2 Signer: certificate SHA-256 digest` (not "Signer #1"); do not rely on `| head -1` under `pipefail`.
- Updater verifies size, SHA-256, package, versionCode and signing cert (falls back to `signerSha256` in update.json); Android itself also refuses a wrong-key update.
- Overlay needs `SYSTEM_ALERT_WINDOW`; its foreground service uses type `dataSync`.

## Checklist for each task
Plan -> read related code -> implement -> static checks -> bump nothing manually (release.sh does) -> push -> verify `compile-check` -> `release.sh <new version>` -> test inside the app (Update Center) -> report honestly.
