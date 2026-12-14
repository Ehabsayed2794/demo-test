# 2026-12-13 — Disconnect overhaul + Manual Pause (owner rulings)

> The owner's rulings of 2026-12-13 on the disconnect vote, given in chat and
> confirmed item by item («بالظبط» + the numbered answers 1–6). Codified as
> Amendment A9 in `docs/rules/CANONICAL_RULES.md`. This record is the
> implementation-side summary: what changed in code, and the two technical
> questions the owner delegated («دا جزء تقني انا مش فاهمه») with the readings
> chosen.

## The rulings (owner's words, condensed)

1. **Permanent replacement by disconnect is cancelled.** «البوت بيبقى صاحب
   الكرسي نهائيًا دي تتلغي» — it exists only when the seat disconnects more
   than seven times («يخرج ويدخل أكتر من ٧ مرات يستبعد نهائيًا والبوت يكمل»):
   the **eighth** detected episode excludes the seat permanently. (Plus the
   pre-existing 7th-inactivity-takeover permanence, unchanged.)
2. **At the 90 s pause's expiry the vote repeats** — same question, fresh
   30 s window — instead of replacing.
3. **During the pause, «نكمل بالبوت» reopens the vote immediately.** The pause
   stays in force while that ballot runs; a CONTINUE/NO_AGREEMENT win resumes
   play with the configured bot in the seat (still reclaimable), a WAIT win
   grants a fresh 90 s.
4. **Manual Pause from the gear menu**, question «نوقف الماتش؟»: every human
   votes, disconnect majority, unlimited frequency. WAIT pauses 90 s, repeats
   at expiry, reopenable during the pause. (No seat changes hands in this
   vote — nobody is absent.)
5. **Disconnect ≡ Pause.** The disconnect WAIT *is* the pause; there is no
   separate manual-pause concept beyond the gear trigger in (4).

## Delegated technical choices (owner's Q5/Q6 — «أنا مش فاهمه»)

- **Q5 — the permanent charge.** `DisconnectVote.permanentCharge` (UNRANKED
  2 Koz / ROOM none / RANKED no path) is **kept**, now reached only by the
  eighth-episode exclusion (and legacy replaced entries). Settlement is
  unchanged: `disconnectReplacedUids` remains the single provenance list it
  reads. Rationale: the owner cancelled permanent *replacement*, not its
  charge; the eighth-episode exclusion is still a permanent replacement.
- **Q6 — in-flight matches.** No migration: a REPLACED entry written before
  this ruling stays terminal for its match; from deployment the only new
  REPLACED entries are eighth-episode exclusions (no verdict recorded).

## Implementation map

- **Engine** — `DisconnectVoteState`: settled `HOLD` may carry its verdict;
  `REPLACED` verdict optional (eighth episode); `revoteDeadlineMillis` on a
  WAIT entry (the reopened ballot's bound, pause-preserving);
  `disconnectEpisodes` field + fail-closed parse. `ManualPause.kt` (new):
  the manual marker/ballot shapes + the generalized majority
  (`ManualPauseVote.decide`: ≥2 on one side and strictly more).
- **Authority core** — `DisconnectVoteFlow.step`: heartbeat-fresh sweep,
  CONTINUE/NO_AGREEMENT → settled HOLD, WAIT expiry → repeated ballot,
  episode counting + eighth-episode exclusion; `DisconnectVoteFlow.revote`
  (the during-pause reopen). `ManualPauseFlow` (new): open/reopen, cast,
  resolve. `TimeoutResolution.pauseRemaining` unifies both pauses (the
  decision machine obeys either; a reopened ballot extends its pause to its
  own close).
- **Functions** — `revoteDisconnectVote`, `openManualPauseVote`,
  `castManualPauseVote`, `resolveManualPauseVote` callables (+ manifest).
  The restart-open cross-check in `DisconnectVoteDb` now derives the
  deadline from the stored `createdAt` (it still read the pre-refactor
  `deadlineMillis` field — always false since the refactor; fixed here).
- **Services** — `MatchDoc.disconnectEpisodes` / `manualPause`;
  `ManualPausePort` + `CallableManualPause`; `revoteDuringPause` on
  `DisconnectVotePort`; Restart/VoteKick opens refuse while a Manual Pause
  is live. String: `pause_vote_title` EN "Pause the match?" / AR «نوقف
  الماتش؟» (owner's wording).
- **Rules** — unchanged, deliberately: `manualPause`,
  `disconnectEpisodes` and `manualPauseBallots/` are admin-only by
  construction (named by no client validator; the ballots subcollection has
  no rules block), exactly like their disconnect siblings. The SHA pin
  (`firestore.rules.sha256`) therefore does not move.
- **UI** — projection only so far (`MatchDecisionUi.manualPause`,
  `canOpenManualPause`, disconnect `revoteDeadlineMillis`) + VM intents.
  The drawn overlays remain the designer handoff's Phase 0.

## Verification

- Engine: `DisconnectVoteStateTest`, `ManualPauseTest`,
  `DisconnectVoteTest` green.
- Functions: `DisconnectVoteFlowTest` (updated closes + eighth-episode,
  sweep, revote, manual-pause pacing) and new `ManualPauseFlowTest` green
  under `:functions:jsNodeTest`; production bundle compiles.
- Services: `ManualPauseResponseTest` (new) + existing suites green;
  emulator suite extended (episode loop to the eighth exclusion, manual
  open/cast/converge, RANKED not-applicable) — assembled; the instrumented
  run itself is CI's.

## 2026-12-14 — audit fixes (F1, F2, F3)

The independent audit of `4c3f87b` found two cross-mechanism gaps and one
coverage gap; the owner ordered them fixed. No rule value, copy or UI state
changed — these close enforcement holes the rules already named.

- **F1 — one vote at a time, both directions.** `DisconnectVoteFlow.step`
  now takes `voteKickOpen` and refuses to open a queued ballot over a live
  Vote Kick; `DisconnectVoteFlow.revote` refuses the during-pause reopen
  over it. `DisconnectVoteDb.Tx` reads the committed `voteKick/current`
  document inside the resolver's own transaction and passes the flag.
  `VoteKickService.openVoteKick` now refuses while
  `MatchDoc.hasLiveDisconnectVote()` (`VOTE` or `WAIT`), the mirror of the
  existing Restart/Manual Pause gates; Restart's private cross-check reads
  the same predicate. Whichever transaction commits first wins, and the
  other re-reads and refuses — no two live votes can coexist.
- **F2 — no stale re-pause after expiry.** `DisconnectVoteFlow.revote`
  refuses a WAIT whose own bound has passed and which carries no reopened
  ballot (`NO_BALLOT`), and `ManualPauseFlow.open` refuses the same shape on
  the manual marker. The resolver's repeat is the only path back to a
  ballot, so a retried «نكمل بالبوت» / continue-playing press that loses the
  race with expiry cannot extend a pause the table already left.
- **F3 — projection coverage.** `MatchDecisionUiTest` now covers
  `manualPause` (ballot countdown, WAIT reopenability, reopened-ballot
  deadline), `canOpenManualPause` (open ballot, WAIT, RANKED, held seat)
  and the disconnect revote projection.

Verification for this fix: engine 660, functions 700 (+8), services 360
(+1), app 338 (+5) — 2,058 tests, 0 failures, 0 skipped;
`:services:assembleDebugAndroidTest` assembled. Four counterfactuals were
run and each was caught by its intended tests: removing the step's
`voteKickOpen` gate, the revote BUSY gate, the disconnect pause-expiry
guard, and the manual pause-expiry guard. The Vote Kick ↔ disconnect
emulator test is added but, like the rest of the instrumented suite, runs
in CI only.

## 2026-12-14 — owner answers F4/F5 + manual-pause copy

- **F4 (confirmed as built).** When a granted 90 s pause expires, play
  resumes and the ballot repeats over the live table — the repeat never
  stops play. (The during-pause reopen keeps the opposite shape: the pause
  holds until that ballot settles.) No code change.
- **F5 (new solo rule).** The gear "Pause" row exists in ROOM and Play vs
  AI. Where exactly one human is eligible there is no ballot at all —
  the sole human pauses directly, WAIT/CONTINUE choices apply
  immediately, and expiry resumes play instead of repeating. Implemented
  in `ManualPauseFlow` (`open` grants the WAIT directly, `cast` applies
  `Paused`/`Resumed` with no ballot document, `step` clears on expiry) and
  `ManualPauseDb` (marker write / field delete in the same transaction).
  Restart Round already passes solo at open. The multi-human majority is
  untouched.
- **Copy (owner wording).** Manual-pause choices: AR «نكمل لعب» /
  «نستني». The disconnect pair («كمّل بالبوت» / «استنّى») names a bot and
  stays exclusive to the disconnect ballot. App string resources land
  with the S12 overlay card; the Arabic above is recorded verbatim here
  and in CANONICAL_RULES A9.
- **Detection grace cancelled (owner ruling 2026-12-14).**
  `HEARTBEAT_STALE_AFTER_MILLIS` 90_000 → 35_000: one S19 interval (30 s)
  plus 5 s for the due beat to land, so the first missed beat detects and
  the bot + ballot start in the same pass. A literal zero is not
  expressible — `lastSeenAt` is always in the past, so zero would call
  every live player gone. Recorded tradeoff: a transiently missed beat
  can borrow a present seat until the next fresh beat sweeps it back,
  and the detection counts as an episode. Shortening the S19 cadence
  itself (10 s / 5 s beats) was proposed the same day and declined by
  the owner — server writes must not increase — so 35 s at the existing
  30 s cadence is the detection floor.

Verification for this clarification: engine 660, functions 706 (+5 solo
tests; `ManualPauseFlowTest` 15 → 20; +1 first-missed-beat detection test),
services 360, app 338 — 2,064 tests, 0 failures, 0 skipped;
`:services:assembleDebugAndroidTest` assembled. Counterfactuals run and
caught: disabling the solo open gate (2 tests), the solo expiry clear
(1 test), and reverting the detection threshold to 90 s (engine 2 tests +
functions 2 tests).
