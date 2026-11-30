# Artemis (`google/artemis`) — Android automation tool, evaluation (2026-11-17)

**Status:** Verified, **deferred — not installed**. Revisit when a real APK with the 3D character
exists and automated regression tours are needed. Nothing was downloaded or installed.
**3D-character update 2026-11-30:** the **3D character system** is **deferred to product
Version 2** per `docs/decisions/2026-11-30-3d-characters-deferred-to-v2.md`; the revisit
trigger (a real APK with the 3D character) belongs to Version 2. Original retained.

## What it is (verified 2026-11-17, repository README)

- Google's open-source **ARTEMIS** — Android automation for AI agents and test suites.
  17.6k stars, Apache-2.0, `github.com/google/artemis`.
- Turns natural-language instructions into real-device/emulator automation: opens the app, taps,
  reads screens (accessibility hierarchy + OCR + visual), captures logs and screenshots.
- Benchmarks: 99%+ task completion on Google Research's AndroidWorld (100+ tasks).
- Integrates with AI coding assistants via MCP (Antigravity/Claude Code/Codex/Windsurf); ships a CLI,
  an SDK, and a web console; Windows/macOS/Linux; requires USB debugging (device or emulator).

## Where it fits / does not fit

| Need | Artemis fits? |
|---|---|
| Regression tours of the game (boot → lobby → room → shop → results, with screenshots + logs), repeated checks across builds | **Yes — this is its purpose**; a non-programmer owner cannot drive adb scripts, Artemes could |
| Performance measurement (frame time, GPU load, memory, load latency) | **No** — it is an automation driver, not a profiler; GPU/CPU measurement needs Android GPU Inspector / `adb shell dumpsys` / Perfetto, plus a real mid-range device |
| Milestone 1 (Anny male medium world-class) | **No** |
| Milestone 2 baseline (does the APK boot + navigate + logs, one pass) | **No** — plain `adb`/`dumpsys`/logcat by the agent is simpler, free, and has no external service dependency |
| Replace for CI later | Candidate, with owner approval |

## Cost / constraint notes

- Repo: Apache-2.0, free. The automation loop drives an **LLM backend** (Gemini/Claude/GPT-4-class);
  free-tier Gemini may cover it (rate-limited), or a paid key would — **paid keys would violate the
  zero-paid-tools ruling**, so any LLM wiring must use a free tier.
- Pro profile repeatedly sends screen contents (screenshots) to the model — a privacy consideration to
  flag to the owner before any real-device runs with accounts, especially in Ranked matches.
- Setup cost (one-click script installs adb/scrcpy/FFmpeg/uv components) ~30–60 min on first run.

## Decision & revisit trigger

**Deferred.** Milestones 1 and 2 proceed with free local tooling only. **Revisit Artemes when:** (a) a
real APK containing the 3D character boots on the owner's phone, (b) the Android performance gate
passes on a real mid-range device, and (c) we need repeatable UI regression tours on every build —
then register it as a tested tool with a free Gemini key, documented and owner-approved.
