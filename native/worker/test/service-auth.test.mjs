// Service identity (owner ruling 2026-12-02, design option 2): a Firebase ID
// token is verified by the existing verifier and then pinned to an explicit
// subject allow-list. No shared secret exists in this path.

import test from "node:test";
import assert from "node:assert/strict";

import {
  parseServiceSubjects,
  serviceVerifierForEnv,
  SERVICE_SUBJECTS_ENV,
} from "../src/service-auth.js";

test("the allow-list parses a comma-separated set of verified subjects", () => {
  assert.deepEqual(
    parseServiceSubjects({ [SERVICE_SUBJECTS_ENV]: "serviceAccounts/a, serviceAccounts/b" }),
    ["serviceAccounts/a", "serviceAccounts/b"],
  );
  assert.deepEqual(parseServiceSubjects({}), []);
  assert.deepEqual(parseServiceSubjects({ [SERVICE_SUBJECTS_ENV]: "  " }), []);
});

test("only an allow-listed subject is accepted", async () => {
  const verify = async (token) =>
    token === "a" ? { uid: "serviceAccounts/a" } : { uid: "someone-else" };
  const verifier = serviceVerifierForEnv(
    { [SERVICE_SUBJECTS_ENV]: "serviceAccounts/a" },
    verify,
  );
  assert.deepEqual(await verifier("a"), { uid: "serviceAccounts/a" });
  assert.equal(await verifier("b"), null);
});

test("a missing verifier or a missing allow-list denies everything", async () => {
  assert.equal(
    await serviceVerifierForEnv({ [SERVICE_SUBJECTS_ENV]: "serviceAccounts/a" })("a"),
    null,
  );
  assert.equal(
    await serviceVerifierForEnv({}, async () => ({ uid: "serviceAccounts/a" }))("a"),
    null,
  );
});

test("a throwing verifier propagates so dispatch can answer 503, never 401", async () => {
  const verifier = serviceVerifierForEnv(
    { [SERVICE_SUBJECTS_ENV]: "serviceAccounts/a" },
    async () => {
      throw new Error("jwks unreachable");
    },
  );
  await assert.rejects(() => verifier("a"), /jwks unreachable/);
});
