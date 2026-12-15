# AGENTS.md - SARA AI / Mehar Jarvis AI (read first, every session)

First read `AI_GUIDE.md` in this folder completely. It is the source of truth. This file only adds working rules.

## Project
- Existing Android app (Kotlin, no layout XML, UI built in code). Package `com.sara.assistant`. NEVER create a new app, never change package name or signing.
- Folder `~/SaraAI` is a git repo (GitHub `funnychannel1888-cpu/sara-ai-app`). Do not delete `.git`.

## Owner
- Usman: beginner, Android phone only, Termux. Reply in SIMPLE URDU (Roman Urdu is fine). Be patient.
- Give ONE step at a time, one command per code block, say how long it takes, then wait for his screenshot.
- Never ask him to show tokens, passwords or API keys.

## How to work
1. Search and read the real code before editing (grep first). Keep every feature, screen, setting, animation and Store key. No rewrites from scratch. Small, safe, reversible changes.
2. Keep guardrails in `Mood.kt` untouched (no threats, blackmail, guilt-tripping, jealousy, control, abuse).
3. Static checks before every push: balanced braces, no duplicate functions, every helper exists, colour literals like `0xFF112233` need `.toInt()`.
4. No Android compiler on the phone. Compile happens only in GitHub Actions `compile-check`. After `git push` run `gh run list --workflow=compile-check.yml --limit 1` and read errors with `gh run view <id> --log-failed | tail -40`. Fix `e:` errors, push again.
5. Never claim something works unless it compiled. Say clearly what is untested and what Usman must test on the phone.
6. Release only after compile-check is green: `bash ~/SaraAI/release.sh <NEW version>` (always higher than the last release; same version fails). Usman then updates inside the app: Settings > Update Center. Never ask him to uninstall (all data would be lost).
7. Update `RELEASE_NOTES.md` for each version (honest: compiled / not tested).

## Final report format (Urdu)
What changed, what compiled, what is untested, what to test on the phone.
