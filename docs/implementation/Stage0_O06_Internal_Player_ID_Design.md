# O-06 - رقم تعريف اللاعب الدائم (`player_id`) — Phase 0/1 decision note

**Date:** 2026-11-08 (corrected 2026-11-09) · **Status:** PHASE 1 IMPLEMENTED (corrected) · **Branch:** `feat/o06-do-sqlite`
**Decides:** Where the `identities` table lives, what `player_id` is, and what Phase 1 must (and must not) build.

> **Correction (2026-11-09):** the first Phase 1 draft put `identities` inside the
> per-match DO's SQLite. That is wrong: each match is a separate Durable Object
> with its own SQLite file, so the same UID would resolve to a DIFFERENT
> `player_id` in every match — breaking the entire point of the design. The table
> must live in ONE shared store. This document now records the corrected decision.

## Decisions (recorded before any code)

### D-1 - ONE identities table, in ONE CENTRAL store — never in the per-match DO
The `identities` table lives in the **shared D1 database** — the same database
planned to hold the Ranked ledger (`ranked_events`, `match_outbox`) in D3/D7. It
does **not** live in Firestore, is **not mirrored**, and is **not** inside a
per-match Durable Object's SQLite.

Why:
- **D6 (no Firestore on the DO path)** — any Firestore read from the authority path breaks the independence guarantee and forces partial mirroring. D1 is allowed on the DO path.
- **Per-match DO SQLite cannot be the source of truth** — a match DO is identified by `idFromName("match:" + matchId)`; each match gets its own SQLite. An `identities` table inside it forks per match and cannot serve account identity across matches. (This was the Phase 1 design error, corrected and pinned by a regression test.)
- **Single place** — every consumer (`ranked_events`, `outbox`, future `players` bookkeeping) resolves identity in one transactional stretch against the same D1.
- **Firebase `:functions` does not consume `player_id` in this phase** — it keeps using `uid` everywhere. The Firebase-path migration to `player_id` is a later, owner-gated phase, not Phase 1.

### D-2 - `player_id` shape
- **Random v4 UUID** (`crypto.randomUUID()`) generated once per player at first resolution.
- **Not derivable** from Firebase UID (anti-prediction).
- **Never reused**; uniqueness enforced by `PRIMARY KEY (provider, provider_uid)` and `UNIQUE(player_id)`.

### D-3 - Table shape (central store, `CENTRAL_SCHEMA` in `DoStorage.kt`)
```sql
CREATE TABLE IF NOT EXISTS identities (
  provider TEXT NOT NULL,          -- always 'firebase' today
  provider_uid TEXT NOT NULL,      -- the Firebase UID
  player_id TEXT NOT NULL,         -- random v4 UUID
  created_at INTEGER NOT NULL,
  PRIMARY KEY (provider, provider_uid)
);
CREATE UNIQUE INDEX IF NOT EXISTS idx_identities_player ON identities(player_id);
```
Tests apply this schema with `node:sqlite` in-memory (see `freshCentralDb()` in
`DoStorageTest.kt`) as a stand-in for D1. **No D1 instance has been provisioned or
bound to the Worker — that is an explicit owner-gated step** (wrangler
`env.DB` / `[[d1_databases]]` must not be touched without approval).

### D-4 - No PII in the new tables
- `identities` keeps only `(provider, provider_uid, player_id, created_at)`.
- `players` (future) keeps only `player_id` + internal bookkeeping; no email, no phone, no display name copy.
- Firebase stays the sole owner of any contact data the app shows; leaving the game keeps PII where it is.

### D-5 - Anonymous → permanent upgrade
Phase 1 does **not** implement account linking. The plan:
- When the app later links an anonymous Firebase account to an email account, Firebase already preserves the **same Firebase UID** — `identities` needs no change at all.
- If the link were done by replacing the UID (not possible with Firebase when linking), one new `identities` row would be inserted and the `player_id` kept stable via a deterministic mapping.

### D-6 - Phase 1 scope (strict) — 2026-11-09 implementation
- `DoSchema.kt`: identities **removed** from the per-match DO schema; replaced by a NOTE comment directing to the central store.
- `DoStorage.kt`: `internal const val CENTRAL_SCHEMA` (the shared identities schema) + `internal object PlayerId` whose resolver takes any SQL handle: `resolveOrCreate(sql, uid, provider = "firebase")`. The handle is the **central** store (prod: D1 via `env.DB`; tests: shared `node:sqlite`). Race-safe via `INSERT OR IGNORE` + re-read.
- `DoStorageTest.kt`: resolver test uses the shared central fixture; added `theSameUidResolvesToOnePlayerIdAcrossIndependentMatches` (two independent per-match DBs, one shared identities store ⇒ one `player_id`, one row) and `perMatchStorageDoesNotOwnTheIdentityTable` (regression guard).
- **Nothing else:** no call site rewired, no Firestore/Worker/UI/Firebase changes, no D1 provisioned, no commit/merge/deploy.

## How the pieces read the ONE source of truth
- **Worker / DO (Cloudflare):** at settlement time, resolve `uid → player_id` directly against the shared D1 (`env.DB`). The DO may keep a small per-match snapshot of its players' rows for the duration of the match, but the mapping itself is owned by the central store.
- **Functions (Firebase):** unchanged this phase — keeps using `uid`. Migrating the Firebase path is a later, owner-gated phase.
- **No Firestore read of `players/{uid}` on the DO path** (D6). D1 is the only external dependency the authority path needs for identity.

## What Phase 1 explicitly leaves open (later phases, owner-gated)
- Provisioning the real D1 database + `[[d1_databases]]` binding (single account) — **owner approval required before any provisioning/deploy**.
- Writing `player_id` into `profiles`/`timeout_counts`/`settlement_claim`/`ranked_events`.
- Migrating the Firebase `settleMatch` path (`:functions`) onto `player_id`.
- Outbox/drain wiring (D3/D7) referencing `player_id` — D3/D7 tables must be designed on `player_id` from the start regardless.
- Anonymous → email account linking UI.
- Backfill of any pre-existing players (zero real users exist today).

## Costs / risks
- Phase 1 remains **additive schema + one resolver** — no behaviour changes wired yet.
- Test/prod parity: `node:sqlite` is only a stand-in for D1; SQL semantics used here (INSERT OR IGNORE, UNIQUE index) are common to both, but the real D1 binding still needs to happen before prod wiring is real.
- The per-match DO snapshot pattern (copy needed rows at match start) means identity is resolved once per player per match; if a player links accounts mid-match, resolution happens on next match — acceptable at V1 scale.
