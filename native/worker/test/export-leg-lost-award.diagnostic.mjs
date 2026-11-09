// DIAGNOSTIC — NOT part of the green suite, NOT committed, NOT a fix.
//
// Purpose: reproduce the lost-award race the consultant flagged in
// docs/implementation/Stage0_O06_RP_Balance_Decision.md (claim 1), and prove
// the export-leg design's "pre-existing in Firebase" claim is false.
//
// WHY THIS IS A MODEL AND NOT A PRODUCTION-CODE TEST:
//   The export-leg APPLY side is DESIGN ONLY. There is no production code to
//   test against:
//     - Stage0_O06_Export_Leg_Design.md:121  "The apply-leg (Firebase side, new
//       code, deployed later — not in this design step)"
//     - Stage0_O06_Export_Leg_Design.md:133  "The fold itself is never re-run;
//       the apply-leg only moves verdicts, not computation."
//     - grep of native/ finds NO exportEvents / ackEvents / profileUpdate /
//       applyLeg; only a reserved `applied_at` column (DoStorage.kt:355,365).
//   So any test of the apply-leg necessarily models its DOCUMENTED semantics.
//   The model below mirrors those semantics exactly:
//     - absolute folded values, update()-merge, last-writer-wins, no re-fold,
//       dedupe by event_key (Export_Leg_Design.md:118-119,126-133).
//   The DO side mirrors the REAL adapter:
//     - DoStorage.kt:281-293 writeProfile = read current JSON, merge the core's
//       fields, upsert (absolute values).
//   The fold is represented by its VERIFIED output contract:
//     - SettlementDb.kt:846 writes "rp" to finalResolution.rp (ABSOLUTE, computed
//       from the seeded pre-image). The exact delta is irrelevant to the bug;
//       any two non-zero deltas from one shared base reproduce it.
//
// The bug is pure arithmetic in the APPLY step: two absolute values folded from
// one shared pre-image, applied last-writer-wins, lose one delta. It does not
// depend on the fold's internals, so the model is faithful, not a strawman.
//
// Run:  node --test native/worker/test/export-leg-lost-award.diagnostic.mjs
// (Node >= 22.5 for node:sqlite; warning only, no flag.)

import test from "node:test";
import assert from "node:assert/strict";
import { DatabaseSync } from "node:sqlite";

// ── the shared account store (stands in for Firestore players/{uid}) ──────
function freshAccountStore() {
  const db = new DatabaseSync(":memory:");
  db.exec("CREATE TABLE players (uid TEXT PRIMARY KEY, data TEXT NOT NULL, version INTEGER NOT NULL)");
  return db;
}
function seedAccount(db, uid, fields) {
  db.prepare("INSERT INTO players(uid, data, version) VALUES (?,?,0)")
    .run(uid, JSON.stringify(fields));
}
function readAccount(db, uid) {
  const row = db.prepare("SELECT data, version FROM players WHERE uid = ?").get(uid);
  return { fields: JSON.parse(row.data), version: row.version };
}
// The apply-leg's write: Firestore update() = MERGE absolute fields, bump version.
// No re-fold, no delta arithmetic — exactly Export_Leg_Design.md:118-119,126.
function applyAbsolute(db, uid, absoluteFields) {
  const { fields, version } = readAccount(db, uid);
  const merged = { ...fields, ...absoluteFields };
  db.prepare("UPDATE players SET data = ?, version = ? WHERE uid = ?")
    .run(JSON.stringify(merged), version + 1, uid);
}

// ── the per-match DO profile store (mirrors DoStorage.kt:281-293) ─────────
function freshDo() {
  const db = new DatabaseSync(":memory:");
  db.exec("CREATE TABLE profiles (uid TEXT PRIMARY KEY, data TEXT NOT NULL, updated_at INTEGER)");
  return db;
}
function seedDoProfile(db, uid, fields) {
  db.prepare("INSERT INTO profiles(uid, data, updated_at) VALUES (?,?,0)")
    .run(uid, JSON.stringify(fields));
}
// Mirrors DoSettlementTx.writeProfile: read current, merge the core's fields, upsert.
function doWriteProfile(db, uid, fields) {
  const row = db.prepare("SELECT data FROM profiles WHERE uid = ?").get(uid);
  const current = row ? JSON.parse(row.data) : {};
  const merged = { ...current, ...fields };
  db.prepare(
    "INSERT INTO profiles(uid, data, updated_at) VALUES (?,?,0) " +
    "ON CONFLICT(uid) DO UPDATE SET data = excluded.data, updated_at = excluded.updated_at",
  ).run(uid, JSON.stringify(merged));
}
function doReadProfile(db, uid) {
  const row = db.prepare("SELECT data FROM profiles WHERE uid = ?").get(uid);
  return JSON.parse(row.data);
}

// The fold's VERIFIED output contract (SettlementDb.kt:843-871): ABSOLUTE rp
// computed from the seeded pre-image. We model only rp here; the bug is in rp.
// `delta` stands for finalRpDelta(...) — its exact value does not matter.
function foldAbsolute(preImageRp, delta) {
  return { rp: preImageRp + delta };
}

// ── TEST 1: REPRODUCE THE BUG under the current export-leg design ─────────
test("EXPORT-LEG (absolute apply): two concurrent same-player settles LOSE an award", () => {
  const account = freshAccountStore();
  const BASE = 1000;
  seedAccount(account, "u1", { uid: "u1", rp: BASE });

  // Two matches seed from the SAME pre-image BEFORE either exports/applies
  // (the race window of Export_Leg_Design.md:159-165).
  const doA = freshDo();
  const doB = freshDo();
  seedDoProfile(doA, "u1", readAccount(account, "u1").fields); // rp = 1000
  seedDoProfile(doB, "u1", readAccount(account, "u1").fields); // rp = 1000 (same)

  const DELTA_A = 24;
  const DELTA_B = 18;

  // Each match folds inside its own DO and writes ABSOLUTE values (real adapter).
  doWriteProfile(doA, "u1", foldAbsolute(doReadProfile(doA, "u1").rp, DELTA_A)); // rp = 1024
  doWriteProfile(doB, "u1", foldAbsolute(doReadProfile(doB, "u1").rp, DELTA_B)); // rp = 1018

  // Each exports one profileUpdate row carrying ABSOLUTE fields; the apply-leg
  // applies them last-writer-wins (event_key dedupe only stops REPLAY of the
  // SAME row, not two DIFFERENT matches — Export_Leg_Design.md:118-119).
  const exportA = { event_key: "profile:mA:u1", fields: doReadProfile(doA, "u1") };
  const exportB = { event_key: "profile:mB:u1", fields: doReadProfile(doB, "u1") };
  applyAbsolute(account, "u1", exportA.fields); // rp = 1024
  applyAbsolute(account, "u1", exportB.fields); // rp = 1018  (last writer wins)

  const finalRp = readAccount(account, "u1").fields.rp;
  const correctRp = BASE + DELTA_A + DELTA_B; // 1042 — both awards must land

  // THIS ASSERTION FAILS: the design lands 1018, silently dropping match A's +24.
  assert.equal(
    finalRp,
    correctRp,
    `lost award: expected ${correctRp} (both matches), got ${finalRp} ` +
    `(one award shadowed by absolute last-writer-wins)`,
  );
});

// ── TEST 2: CONTRAST — the legacy Firebase transaction does NOT lose it ───
// Models AdminSettlementDb.kt:114-122 (readProfile=tx.get) + :161-167
// (writeProfile=tx.update) inside settleOnce's ONE db.transact block
// (SettlementDb.kt:953-1001), with Firestore's official retry-on-concurrent-edit
// semantics (firebase.google.com/docs/firestore/manage-data/transactions):
// "if a transaction reads documents and another client modifies any of those
// documents, Cloud Firestore retries the transaction" — the WHOLE block re-runs,
// so the fold re-reads the fresh pre-image.
//
// A transaction is split into read / fold / tryCommit so the test can INTERLEAVE
// two racers (both read version 0 before either commits) and force the retry.
function beginTx(db, uid) {
  const { fields, version } = readAccount(db, uid);
  return {
    fields,
    readVersion: version,
    folded: null,
    fold(fn) { this.folded = fn(this.fields); return this; },
    // Commit refuses if the doc changed since the read (optimistic concurrency).
    tryCommit() {
      const now = readAccount(db, uid).version;
      if (now !== this.readVersion) return false; // concurrent edit → must retry
      const res = db.prepare(
        "UPDATE players SET data = ?, version = ? WHERE uid = ? AND version = ?",
      ).run(JSON.stringify({ ...this.fields, ...this.folded }), this.readVersion + 1, uid, this.readVersion);
      return res.changes === 1;
    },
  };
}
// The retry loop the Firestore SDK runs: re-read + re-fold until commit lands.
function runTx(db, uid, fn) {
  for (let attempt = 0; attempt < 10; attempt++) {
    const tx = beginTx(db, uid).fold(fn);
    if (tx.tryCommit()) return tx.folded;
  }
  throw new Error("transaction failed to converge");
}

test("LEGACY FIREBASE (concurrent read-fold-write, retry re-folds): both awards LAND", () => {
  const account = freshAccountStore();
  const BASE = 1000;
  seedAccount(account, "u1", { uid: "u1", rp: BASE });
  const DELTA_A = 24;
  const DELTA_B = 18;
  const foldA = (f) => foldAbsolute(f.rp, DELTA_A);
  const foldB = (f) => foldAbsolute(f.rp, DELTA_B);

  // FORCE the race: both transactions read version 0 and fold from rp=1000
  // BEFORE either commits (the exact window the export-leg doc calls
  // "pre-existing in Firebase").
  const txA = beginTx(account, "u1").fold(foldA); // reads 1000 → 1024
  const txB = beginTx(account, "u1").fold(foldB); // reads 1000 → 1018 (stale base)

  // A commits first.
  assert.equal(txA.tryCommit(), true, "A commits against version 0");
  // B's commit MUST fail: players/{uid} changed since B read it.
  assert.equal(txB.tryCommit(), false, "B detects the concurrent edit and is refused");

  // Firestore retries B's WHOLE transaction: re-read fresh (1024) + re-fold.
  const bResult = runTx(account, "u1", foldB); // re-reads 1024 → 1042
  assert.equal(bResult.rp, BASE + DELTA_A + DELTA_B, "B re-folds from the fresh pre-image");

  const finalRp = readAccount(account, "u1").fields.rp;
  assert.equal(finalRp, BASE + DELTA_A + DELTA_B, "Firebase tx serializes: both awards land (1042)");
});

// ── TEST 3: FIX DIRECTION (Option A) — delta apply lands both awards ──────
// Diagnostic only: shows the commutative-delta direction the consultant
// recommends. NOT implemented in production; awaiting owner approval.
test("DELTA APPLY (Option A direction): both awards LAND, order-independent", () => {
  const account = freshAccountStore();
  const BASE = 1000;
  seedAccount(account, "u1", { uid: "u1", rp: BASE });
  db_exec_delta(account, "u1", 24, "settle:mA:u1");
  db_exec_delta(account, "u1", 18, "settle:mB:u1");
  // redelivery of mA is a no-op (event_key dedupe)
  db_exec_delta(account, "u1", 24, "settle:mA:u1");
  assert.equal(readAccount(account, "u1").fields.rp, BASE + 24 + 18);
});

function db_exec_delta(db, uid, delta, eventKey) {
  db.exec("CREATE TABLE IF NOT EXISTS ranked_events (event_key TEXT PRIMARY KEY)");
  // One atomic batch: conditional delta UPDATE + idempotent event INSERT.
  db.exec("BEGIN");
  try {
    const { fields, version } = readAccount(db, uid);
    const already = db.prepare("SELECT 1 FROM ranked_events WHERE event_key = ?").get(eventKey);
    if (!already) {
      db.prepare("UPDATE players SET data = ?, version = ? WHERE uid = ?")
        .run(JSON.stringify({ ...fields, rp: fields.rp + delta }), version + 1, uid);
      db.prepare("INSERT INTO ranked_events(event_key) VALUES (?)").run(eventKey);
    }
    db.exec("COMMIT");
  } catch (e) {
    db.exec("ROLLBACK");
    throw e;
  }
}