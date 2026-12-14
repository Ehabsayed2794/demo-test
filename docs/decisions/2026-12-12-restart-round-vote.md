# 2026-12-12 — Restart Round vote: owner rulings (pointer record)

Source: owner chat rulings during the S12–S15 screen-by-screen review
(2026-12-12/13), implemented in PR #216 (`feature/restart-round-vote`,
commit `6d14aaa` + follow-up fixes). This file is the durable pointer the
code comments cite; the authoritative charge values live in
`native/engine/.../LeaveMatch.kt` (`decideLeave`, `seventhTakeoverCharge`)
and `DisconnectVote.kt` (`permanentCharge`).

## Rulings

1. Any seated human may open a restart vote at any point in the live round.
2. Once per player per round (recorded at open, consumed whatever the
   outcome; leaving/rejoining does not refund; allowance returns next round).
3. All match modes, including deferred Ranked.
4. Passage requires **unanimous YES of eligible humans**; bot-held seats
   hold no slot and never vote. The initiator's YES is cast at open.
   The electorate is **frozen at open** (a departed uncast voter blocks
   passage until expiry; a cast ballot stands).
5. Window: 15 seconds. Expiry with no unanimity cancels the restart.
6. No reason required to open — and Vote Kick likewise loses its reason
   requirement (same ruling).
7. No Koz charges for opening, failing, or passing a restart vote.
8. One vote at a time across mechanisms: no new vote while a restart vote,
   Vote Kick, or a disconnect ballot (VOTE/WAIT) is open.
9. On PASSED the round restarts from the Dash Call step at the **same round
   number**; cumulative scores unchanged; in-round bids/tricks discarded;
   the round is re-dealt (no archive of the discarded attempt).
10. Scope of the first delivery: engine + services + tests + EN strings —
    **no UI** (gear menu / vote card are a later design pass), AR strings
    pending owner-approved wording (EN fallback until then).

## Penalty facts the UI warning line must use (engine, current)

| Event | ROOM | RANKED / UNRANKED |
|---|---|---|
| Explicit leave | 1 Koz | 2 Koz |
| 15s timeout removal | 1 Koz | 2 Koz |
| Vote-kick removal | 2 Koz | 2 Koz |
| 7th-takeover removal | 1 Koz | 2 Koz |
| Permanent disconnect replacement | none | 2 Koz (Ranked: n/a — no disconnect vote) |

Known stale-comment discrepancy: `RankedStats.kt` header says a
vote-kicked removal is "1 Koz, final (D10 as amended)"; the executable
engine (`LeaveMatch.decideLeave` → `KozCharge.Koz2`, Q14d(1) 2026-10-22)
and the pinned contract test govern at 2 Koz. Recorded here so the UI
warning sentence quotes 2 Koz for being kicked.

## Pending (separate approvals)

- `firestore.rules`: restartVote block + parent-write validators —
  required before the feature can run on Firebase (deny-by-default).
  Owner approval requested 2026-12-13, pending.
- Manual Pause trigger: no code mechanism exists (the implemented pause is
  the disconnect-vote WAIT outcome, 90s). Gear-menu Pause semantics are an
  open owner ruling.
- Arabic strings for `restart_*` and the gear penalty warning.

## Addendum (2026-12-13, owner rulings after the code-first pass)

- Restart vote copy is title + buttons ONLY: EN "Restart this round?" /
  AR «نعيد الراوند؟»; YES = EN "Yes, restart" / AR «ماشى»; NO = EN
  "No, keep playing" / AR «لا». The body string was deleted from both
  locales, and there is NO expiry-outcome text and NO disabled-reason
  caption anywhere (owner: no unnecessary text).
- The gear penalty warning sentence is cancelled entirely (owner); the
  `gear_penalty_warning` string was removed in the review-fix commit.
- Manual Pause: the pause vote opens automatically when a player
  disconnects (existing disconnect flow) and manually from the gear menu;
  every human votes; majority = the disconnect-vote rule generalized
  (at least two on one side and strictly more than the other; held seat
  excluded); frequency unlimited. WAIT pauses 90 s, the vote repeats at
  expiry, and a Continue-with-bot button during a disconnect pause opens
  the same 30 s vote. IMPLEMENTED 2026-12-13 under the disconnect overhaul
  (CANONICAL_RULES Amendment A9; `docs/decisions/2026-12-13-disconnect-pause-overhaul.md`),
  which also cancelled permanent replacement by disconnect alone (only the
  eighth detected episode, or the 7th takeover, replaces permanently).
- Overlays design: identical screens in ROOM/RANKED/UNRANKED/Play-vs-AI;
  mode-gated controls render dimmed + disabled (no reason text), never
  hidden. The topbar ↻ restart button is removed in the overlays design
  (restart requests live in the gear menu only).
