// Restart Round vote — rules layer (owner ruling 2026-12-12).
//
// The restartVote subcollection (mirroring voteKick) plus the two parent
// writes the service makes: the once-per-round request record and the
// PASSED round reset (dealtRound REWINDS for the same-round re-deal, so
// the reset validator routes ahead of the forward-only hand-deal branch
// on the restartCount marker). Majority math stays services-side; these
// checks pin shape, membership, immutability, deadlines, and the
// getAfter() PASSED proof for the reset.
//
//   * R1: create accepts a valid OPEN (initiator YES, others null) and a
//     solo-electorate PASSED; refuses initiator mismatch and multi-slot
//     PASSED creates;
//   * R2: cast accepts exactly one eligible seat's own ballot, refuses a
//     second cast and a cast by a seat holding no slot;
//   * R3: get is players-only;
//   * R4: the sweep accepts an overdue ballot, refuses an early one;
//   * R5: the request record write lands and refuses out-of-range rounds;
//   * R6: the reset write lands ONLY against a PASSED vote with the
//     dealtRound rewound; refused against OPEN and with dealtRound kept;
//   * R7: the sha pin moves with the rules.
//
// Same harness as every other *.rules-emulator.test.cjs in this suite.
//
// Doc ids carry a per-run suffix (shared emulator, no clearing).
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails
} = require("@firebase/rules-unit-testing");
const firebaseCompat = require("firebase/compat/app");
require("firebase/compat/firestore");
const FieldValue = firebaseCompat.firestore.FieldValue;
var crypto = require("crypto");
var fs = require("fs");

var REPO_ROOT = require("path").join(__dirname, "..");

var pass = 0, fail = 0;
function check(label, ok) {
  if (ok) { console.log("PASS  " + label); pass++; }
  else { console.log("FAIL  " + label); fail++; }
}
async function okSucceeds(label, op) {
  try { await assertSucceeds(op); check(label, true); }
  catch (e) { check(label + " — unexpected denial: " + e.message, false); }
}
async function okFails(label, op) {
  try { await assertFails(op); check(label, true); }
  catch (e) { check(label + " — write was ACCEPTED, must be denied", false); }
}

var uidA = "uidA", uidB = "uidB", uidC = "uidC", uidD = "uidD";
var PLAYERS = [uidA, uidB, uidC, uidD];
var SEATS = { p1: uidA, p2: uidB, p3: uidC, p4: uidD };
var RUN = Date.now().toString(36) + Math.floor(Math.random() * 1e6).toString(36);

// A seated four-human match, mid round 3: dealt, bids live, one log entry.
function baseMatch(botSeats) {
  return {
    roomId: "room-restart", players: PLAYERS.slice(), status: "in_game",
    createdAt: 1, currentRound: 3, maxRounds: 18, extendedRounds: [],
    dealer: uidA, turn: uidA, seats: Object.assign({}, SEATS), version: 1,
    biddingOpen: true, bids: { p1: 4, p2: 3, p3: 2, p4: 4 }, lastBidSeat: "p4",
    cardLog: [], lastCardSeat: null, cardPhase: null,
    biddingLog: [{ seatId: "p1", actionType: "AUCTION_BID", round: 3 }],
    gameState: { initialized: true, dealtRound: 3 },
    gameType: "FULL", scoringMode: "NORMAL", mode: "ROOM",
    botSeats: botSeats || [], updatedAt: 1
  };
}

function openVote(matchId, status, votes) {
  return {
    matchId: matchId, initiatorSeat: "p1", votes: votes, status: status,
    roundOpened: 3, createdAt: FieldValue.serverTimestamp(), version: 1
  };
}

var EXPIRED_STAMP = new Date(Date.now() - 20000);
var ALL_NULL_BUT_P1_YES = { p1: "YES", p2: null, p3: null, p4: null };

function resetWrite(dealtRound) {
  return {
    biddingOpen: true,
    bids: { p1: null, p2: null, p3: null, p4: null },
    lastBidSeat: null, biddingCycle: 0, turn: null, cardPhase: null,
    cardLog: [], biddingLog: [],
    gameState: { initialized: true, dealtRound: dealtRound },
    restartCount: 1, version: 2, updatedAt: 2
  };
}

async function seed(db, path, data) {
  var parts = path.split("/");
  var ref = db;
  for (var i = 0; i < parts.length; i += 2) ref = ref.collection(parts[i]).doc(parts[i + 1]);
  await ref.set(data);
}

async function main() {
  var testEnv;
  try {
    testEnv = await initializeTestEnvironment({
      projectId: "demo-test-ci",
      firestore: {
        rules: fs.readFileSync(REPO_ROOT + "/firestore.rules", "utf8"),
        host: "127.0.0.1",
        port: 8080
      }
    });
  } catch (e) {
    console.log("EMULATOR NOT REACHABLE — " + e.message);
    console.log("A real Firestore Rules Emulator must be running at 127.0.0.1:8080 for this suite.");
    console.log("\n=== RESULTS ===\n0 passed, 0 failed (emulator required; nothing was silently ignored)");
    process.exitCode = 2;
    return;
  }

  var A = testEnv.authenticatedContext(uidA);
  var B = testEnv.authenticatedContext(uidB);
  var X = testEnv.authenticatedContext("uidOutsider");

  var ID = {
    open: "m-restart-" + RUN + "-open",
    solo: "m-restart-" + RUN + "-solo",
    multi: "m-restart-" + RUN + "-multi",
    sweep: "m-restart-" + RUN + "-sweep",
    request: "m-restart-" + RUN + "-request",
    requestBad: "m-restart-" + RUN + "-request-bad",
    resetOk: "m-restart-" + RUN + "-reset-ok",
    resetOpen: "m-restart-" + RUN + "-reset-open",
    resetWrong: "m-restart-" + RUN + "-reset-wrong"
  };

  await testEnv.withSecurityRulesDisabled(async function (ctx) {
    var db = ctx.firestore();
    await seed(db, "matches/" + ID.open, baseMatch([]));
    await seed(db, "matches/" + ID.solo, baseMatch(["p2", "p3", "p4"]));
    await seed(db, "matches/" + ID.multi, baseMatch([]));
    await seed(db, "matches/" + ID.sweep, baseMatch([]));
    await seed(db, "matches/" + ID.request, baseMatch([]));
    await seed(db, "matches/" + ID.requestBad, baseMatch([]));
    await seed(db, "matches/" + ID.resetOk, baseMatch([]));
    await seed(db, "matches/" + ID.resetOpen, baseMatch([]));
    await seed(db, "matches/" + ID.resetWrong, baseMatch([]));
    await seed(db, "matches/" + ID.sweep + "/restartVote/current",
      { matchId: ID.sweep, initiatorSeat: "p1", votes: ALL_NULL_BUT_P1_YES,
        status: "OPEN", roundOpened: 3, createdAt: EXPIRED_STAMP, version: 1 });
    await seed(db, "matches/" + ID.resetOk + "/restartVote/current",
      { matchId: ID.resetOk, initiatorSeat: "p1", votes: { p1: "YES", p2: "YES", p3: "YES", p4: "YES" },
        status: "PASSED", roundOpened: 3, createdAt: FieldValue.serverTimestamp(), version: 4 });
    await seed(db, "matches/" + ID.resetOpen + "/restartVote/current",
      { matchId: ID.resetOpen, initiatorSeat: "p1", votes: ALL_NULL_BUT_P1_YES,
        status: "OPEN", roundOpened: 3, createdAt: FieldValue.serverTimestamp(), version: 1 });
    await seed(db, "matches/" + ID.resetWrong + "/restartVote/current",
      { matchId: ID.resetWrong, initiatorSeat: "p1", votes: { p1: "YES", p2: "YES", p3: "YES", p4: "YES" },
        status: "PASSED", roundOpened: 3, createdAt: FieldValue.serverTimestamp(), version: 4 });
  });

  function voteRef(ctx, matchId) {
    return ctx.firestore().collection("matches").doc(matchId)
      .collection("restartVote").doc("current");
  }
  function matchRef(ctx, matchId) {
    return ctx.firestore().collection("matches").doc(matchId);
  }

  // ════════════════════════════════════════════════════════════════
  // R1. the open write
  // ════════════════════════════════════════════════════════════════
  await okSucceeds("R1.1 POSITIVE: a valid OPEN lands (initiator YES, others null)",
    voteRef(A, ID.open).set(openVote(ID.open, "OPEN", Object.assign({}, ALL_NULL_BUT_P1_YES))));

  await okFails("R1.2 NEGATIVE: initiator mismatch is refused (uidB writes p1's ballot)",
    voteRef(B, ID.open).set(openVote(ID.open, "OPEN", Object.assign({}, ALL_NULL_BUT_P1_YES))));

  await okSucceeds("R1.3 POSITIVE: a solo-electorate PASSED opens (only p1 holds a slot)",
    voteRef(A, ID.solo).set(openVote(ID.solo, "PASSED", { p1: "YES" })));

  await okFails("R1.4 NEGATIVE: a multi-slot PASSED create is refused",
    voteRef(A, ID.multi).set(openVote(ID.multi, "PASSED", Object.assign({}, ALL_NULL_BUT_P1_YES))));

  // ════════════════════════════════════════════════════════════════
  // R2. the cast write
  // ════════════════════════════════════════════════════════════════
  await okSucceeds("R2.1 POSITIVE: p2 casts YES on the open vote",
    voteRef(B, ID.open).update({
      votes: { p1: "YES", p2: "YES", p3: null, p4: null }, status: "OPEN", version: 2
    }));

  await okFails("R2.2 NEGATIVE: p2 cannot cast twice (locked ballot)",
    voteRef(B, ID.open).update({
      votes: { p1: "YES", p2: "NO", p3: null, p4: null }, status: "FAILED_NO", version: 3
    }));

  await okFails("R2.3 NEGATIVE: a bot-held seat with no slot cannot cast",
    voteRef(B, ID.solo).update({
      votes: { p1: "YES", p2: "YES" }, status: "OPEN", version: 2
    }));

  // ════════════════════════════════════════════════════════════════
  // R3. reads are players-only
  // ════════════════════════════════════════════════════════════════
  await okSucceeds("R3.1 POSITIVE: a seated player reads the vote",
    voteRef(A, ID.open).get());

  await okFails("R3.2 NEGATIVE: an outsider cannot read the vote",
    voteRef(X, ID.open).get());

  // ════════════════════════════════════════════════════════════════
  // R4. the sweep write (expiry settlement)
  // ════════════════════════════════════════════════════════════════
  await okFails("R4.1 NEGATIVE: settling before the deadline is refused",
    voteRef(A, ID.open).update({
      votes: { p1: "YES", p2: "YES", p3: null, p4: null },
      status: "FAILED_TIMEOUT", version: 3
    }));

  await okSucceeds("R4.2 POSITIVE: settling after the deadline lands",
    voteRef(A, ID.sweep).update({
      votes: ALL_NULL_BUT_P1_YES, status: "FAILED_TIMEOUT", version: 2
    }));

  // ════════════════════════════════════════════════════════════════
  // R5. the request-record write on the parent
  // ════════════════════════════════════════════════════════════════
  await okSucceeds("R5.1 POSITIVE: the once-per-round record lands",
    matchRef(A, ID.request).update({
      restartRequestRounds: { p1: 3 }, version: 2, updatedAt: 2
    }));

  await okFails("R5.2 NEGATIVE: a round value beyond the live round is refused",
    matchRef(A, ID.requestBad).update({
      restartRequestRounds: { p1: 99 }, version: 2, updatedAt: 2
    }));

  // ════════════════════════════════════════════════════════════════
  // R6. the PASSED round reset on the parent
  // ════════════════════════════════════════════════════════════════
  // The reset validator proves legitimacy via getAfter() on the vote doc,
  // which is only defined inside a transaction — the service always writes
  // the reset inside its transaction, so the test mirrors that exactly.
  function resetTx(ctx, matchId, dealtRound) {
    return ctx.firestore().runTransaction(async function (tx) {
      tx.update(matchRef(ctx, matchId), resetWrite(dealtRound));
    });
  }

  await okSucceeds("R6.1 POSITIVE: the reset lands against a PASSED vote (dealtRound rewound)",
    resetTx(A, ID.resetOk, 2));

  await okFails("R6.2 NEGATIVE: the reset is refused while the vote is still OPEN",
    resetTx(A, ID.resetOpen, 2));

  await okFails("R6.3 NEGATIVE: the reset is refused when dealtRound is not rewound",
    resetTx(A, ID.resetWrong, 3));

  // ════════════════════════════════════════════════════════════════
  // R7. the pin — the rules and the recorded hash move together
  // ════════════════════════════════════════════════════════════════
  var rulesBytes = fs.readFileSync(REPO_ROOT + "/firestore.rules");
  var actualSha = crypto.createHash("sha256").update(rulesBytes).digest("hex");
  var pinnedSha = fs.readFileSync(REPO_ROOT + "/firestore.rules.sha256", "utf8")
    .match(/^[0-9a-f]{64}/);
  check("R7.1 sha256(firestore.rules) equals the recorded pin",
    pinnedSha !== null && actualSha === pinnedSha[0],
    pinnedSha === null ? "pin unreadable" : "actual " + actualSha + " != pinned " + pinnedSha[0]);

  console.log("\n=== RESULTS ===\n" + pass + " passed, " + fail + " failed");
  if (fail > 0) process.exitCode = 1;
  // Terminate every authenticated context (A/B/X above), otherwise their
  // gRPC channels keep Node alive after the assertions finish and the
  // runner kills this file as TIMED OUT (the phase3 suite's own pattern).
  await testEnv.cleanup();
}

main().catch(function (e) {
  console.error("HARNESS CRASHED: " + ((e && e.stack) || e));
  process.exitCode = 1;
});
