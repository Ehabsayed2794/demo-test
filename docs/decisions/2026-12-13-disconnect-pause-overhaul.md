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
